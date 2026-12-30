package psp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import psp.common.ApiException;
import psp.integration.paypal.FxClient;
import psp.integration.paypal.PayPalClient;
import psp.model.Client;
import psp.model.ClientPaymentMethod;
import psp.model.PayPalPayment;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.PayPalPaymentRepository;
import psp.repository.TransactionRepository;
import psp.security.CryptoService;
import psp.service.BankPaymentStartService.CheckoutRedirect;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class PayPalPaymentService implements PaymentMethodHandler {

	private static final Logger log = LoggerFactory.getLogger(PayPalPaymentService.class);
	private static final String CODE = "PAYPAL";
	private static final PageRequest BATCH = PageRequest.of(0, 5);
	private static final Duration PENDING_GRACE = Duration.ofHours(2);
	private static final BigDecimal MIN_AMOUNT = new BigDecimal("0.01");
	private static final Set<String> SUPPORTED = Set.of("USD", "EUR", "GBP", "CHF", "AUD", "CAD", "SEK", "NOK",
			"DKK", "PLN", "CZK", "NZD", "SGD", "HKD", "ILS", "MXN", "PHP", "THB");

	private final TransactionRepository transactions;
	private final PayPalPaymentRepository payments;
	private final ClientPaymentMethodRepository methods;
	private final PayPalClient paypal;
	private final FxClient fx;
	private final CryptoService crypto;
	private final ObjectMapper json;
	private final AuditService audit;
	private final BankPaymentStartService returns;
	private final TransactionTemplate transaction;
	private final String publicUrl;
	private final String currency;

	public PayPalPaymentService(TransactionRepository transactions, PayPalPaymentRepository payments,
	                            ClientPaymentMethodRepository methods, PayPalClient paypal, FxClient fx,
	                            CryptoService crypto, ObjectMapper json, AuditService audit,
	                            BankPaymentStartService returns, PlatformTransactionManager manager,
	                            @Value("${psp.public.frontend-url:https://localhost:5174}") String publicUrl,
	                            @Value("${psp.paypal.currency:USD}") String currency) {
		if (!SUPPORTED.contains(currency)) {
			throw new IllegalArgumentException("Unsupported PayPal currency " + currency);
		}
		this.transactions = transactions;
		this.payments = payments;
		this.methods = methods;
		this.paypal = paypal;
		this.fx = fx;
		this.crypto = crypto;
		this.json = json;
		this.audit = audit;
		this.returns = returns;
		this.transaction = new TransactionTemplate(manager);
		this.publicUrl = publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
		this.currency = currency;
	}

	@Override
	public String code() {
		return CODE;
	}

	@Override
	public CheckoutRedirect start(UUID id) {
		Transaction peek = transactions.findById(id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));
		BigDecimal rate = payments.existsById(id) ? null : fx.rate(peek.getCurrency(), currency);

		Prepared prepared = transaction.execute(status -> prepare(id, rate));
		if (prepared.redirect() != null) {
			return prepared.redirect();
		}
		PayPalClient.Order order = paypal.createOrder(prepared.credentials(), id, prepared.amount(), currency,
				URI.create(publicUrl + "/api/public/payments/" + id + "/paypal-return"),
				URI.create(publicUrl + "/api/public/payments/" + id + "/paypal-cancel"));
		return transaction.execute(status -> saveOrder(id, order));
	}

	private Prepared prepare(UUID id, BigDecimal rate) {
		Transaction tx = lock(id);
		if (!Instant.now().isBefore(tx.getExpiresAt())) {
			throw new ApiException(HttpStatus.GONE, "Payment page has expired");
		}
		if (!tx.getClient().isActive()) {
			throw new ApiException(HttpStatus.FORBIDDEN, "Merchant is inactive");
		}
		PayPalPayment existing = payments.findById(id).orElse(null);

		if (tx.getStatus() == TransactionStatus.IN_PROGRESS) {
			if (existing == null) {
				throw new ApiException(HttpStatus.CONFLICT, "Payment was already started with another method");
			}
			if (existing.getApproveUrl() != null) {
				return new Prepared(null, null,
						new CheckoutRedirect(URI.create(existing.getApproveUrl()), tx.getExpiresAt()));
			}
			return new Prepared(credentials(tx.getClient()), existing.getAmount(), null);
		}
		if (tx.getStatus() != TransactionStatus.CREATED) {
			throw new ApiException(HttpStatus.CONFLICT, "Transaction is already being processed");
		}

		ClientPaymentMethod subscription = methods.findByClientIdAndPaymentMethodCode(tx.getClient().getId(), CODE)
				.filter(ClientPaymentMethod::isActive)
				.filter(s -> s.getPaymentMethod().isActive())
				.orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "PayPal is not enabled for this merchant"));
		PayPalClient.Credentials credentials = credentials(tx.getClient());
		if (rate == null) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Exchange rate is not available");
		}
		BigDecimal converted = tx.getAmount().multiply(rate).setScale(2, RoundingMode.HALF_UP);
		if (converted.compareTo(MIN_AMOUNT) < 0) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Amount is too small for PayPal");
		}
		payments.save(new PayPalPayment(id, converted, currency, rate));
		tx.setPaymentMethod(subscription.getPaymentMethod());
		tx.setStatus(TransactionStatus.IN_PROGRESS);
		return new Prepared(credentials, converted, null);
	}

	private CheckoutRedirect saveOrder(UUID id, PayPalClient.Order order) {
		Transaction tx = lock(id);
		PayPalPayment payment = payments.findById(id)
				.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PayPal payment does not exist"));
		String approveUrl = order.approveUrl();
		if (tx.getStatus() != TransactionStatus.IN_PROGRESS || order.id() == null || approveUrl == null
				|| !isPayPalUrl(approveUrl)
				|| (payment.getOrderId() != null && !payment.getOrderId().equals(order.id()))
				|| (order.unit() != null && order.unit().customId() != null
				&& !id.toString().equals(order.unit().customId()))) {
			throw new ApiException(HttpStatus.CONFLICT, "PayPal response conflicts with the payment state");
		}
		payment.attachOrder(order.id(), approveUrl);
		return new CheckoutRedirect(URI.create(approveUrl), tx.getExpiresAt());
	}

	public URI handleReturn(UUID id, String token) {
		PayPalPayment payment = payments.findById(id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PayPal payment does not exist"));
		if (token != null && payment.getOrderId() != null && !token.equals(payment.getOrderId())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Unexpected PayPal order");
		}
		try {
			reconcile(id, true);
		} catch (RuntimeException exception) {
			log.warn("PayPal return could not be settled for {} ({})", id, exception.getClass().getSimpleName());
		}
		return returns.parkingReturn(id);
	}

	public URI cancelLocation(UUID id) {
		return URI.create(publicUrl + "/pay/" + id);
	}

	@Scheduled(fixedDelayString = "${psp.paypal.poll-delay-ms:5000}")
	public void pollPayPal() {
		for (UUID id : payments.dueForPolling(TransactionStatus.IN_PROGRESS, Instant.now(), BATCH)) {
			try {
				reconcile(id, false);
			} catch (RuntimeException exception) {
				log.warn("PayPal payment {} will be checked again ({})", id, exception.getClass().getSimpleName());
			}
		}
	}

	private void reconcile(UUID id, boolean force) {
		Poll poll = transaction.execute(status -> claim(id, force));
		if (poll == null) {
			return;
		}
		if (poll.orderId() == null) {
			if (!Instant.now().isBefore(poll.expiresAt())) {
				transaction.executeWithoutResult(status -> finish(id, TransactionStatus.EXPIRED));
			}
			return;
		}
		PayPalClient.Order order = paypal.getOrder(poll.credentials(), poll.orderId());
		String state = order.status() == null ? "" : order.status();
		switch (state) {
			case "COMPLETED" -> transaction.executeWithoutResult(status -> applyCapture(id, order));
			case "APPROVED" -> captureApproved(id, poll);
			case "VOIDED" -> transaction.executeWithoutResult(status -> finish(id, TransactionStatus.FAILED));
			default -> {
				if (!Instant.now().isBefore(poll.expiresAt())) {
					transaction.executeWithoutResult(status -> finish(id, TransactionStatus.EXPIRED));
				}
			}
		}
	}

	private void captureApproved(UUID id, Poll poll) {
		if (!Instant.now().isBefore(poll.expiresAt())) {
			transaction.executeWithoutResult(status -> finish(id, TransactionStatus.EXPIRED));
			return;
		}
		try {
			PayPalClient.Order captured = paypal.capture(poll.credentials(), poll.orderId(), id);
			transaction.executeWithoutResult(status -> applyCapture(id, captured));
		} catch (PayPalClient.DeclinedException declined) {
			transaction.executeWithoutResult(status -> finish(id, TransactionStatus.FAILED));
		}
	}

	private Poll claim(UUID id, boolean force) {
		Transaction tx = lock(id);
		PayPalPayment payment = payments.findById(id).orElse(null);
		Instant now = Instant.now();
		if (payment == null || tx.getStatus() != TransactionStatus.IN_PROGRESS) {
			return null;
		}
		if (!force && payment.getPollAfter() != null && now.isBefore(payment.getPollAfter())) {
			return null;
		}
		payment.schedulePoll(now.plusSeconds(10));
		PayPalClient.Credentials credentials = payment.getOrderId() == null ? null : credentials(tx.getClient());
		return new Poll(payment.getOrderId(), tx.getExpiresAt(), credentials);
	}

	private void applyCapture(UUID id, PayPalClient.Order order) {
		Transaction tx = lock(id);
		if (tx.getStatus() != TransactionStatus.IN_PROGRESS) {
			return;
		}
		PayPalPayment payment = payments.findById(id)
				.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "PayPal payment does not exist"));
		PayPalClient.Capture capture = order.firstCapture();
		if (!"COMPLETED".equals(order.status()) || capture == null || capture.status() == null) {
			log.warn("PayPal order for {} has no final capture yet", id);
			return;
		}
		Instant now = Instant.now();
		payment.recordCapture(capture.id());
		switch (capture.status()) {
			case "COMPLETED" -> settle(tx, matches(id, payment, order, capture)
					? TransactionStatus.SUCCESS : TransactionStatus.ERROR);
			case "PENDING" -> {
				if (now.isAfter(tx.getExpiresAt().plus(PENDING_GRACE))) {
					settle(tx, TransactionStatus.ERROR);
				} else {
					payment.schedulePoll(now.plusSeconds(30));
				}
			}
			case "DECLINED", "FAILED" -> settle(tx, TransactionStatus.FAILED);
			default -> settle(tx, TransactionStatus.ERROR);
		}
	}

	private boolean matches(UUID id, PayPalPayment payment, PayPalClient.Order order, PayPalClient.Capture capture) {
		PayPalClient.PurchaseUnit unit = order.unit();
		BigDecimal paid = capture.amount() == null ? null : capture.amount().decimal();
		return unit != null && id.toString().equals(unit.customId())
				&& capture.amount() != null && payment.getCurrency().equals(capture.amount().currencyCode())
				&& paid != null && payment.getAmount().compareTo(paid) == 0;
	}

	private void finish(UUID id, TransactionStatus status) {
		Transaction tx = lock(id);
		if (tx.getStatus() == TransactionStatus.IN_PROGRESS) {
			settle(tx, status);
		}
	}

	private void settle(Transaction tx, TransactionStatus status) {
		tx.setStatus(status);
		tx.scheduleCallback(Instant.now());
		audit.logPaymentFinalized(tx);
	}

	@Override
	public void validateConfig(String plainConfig) {
		if (plainConfig == null || plainConfig.isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "PayPal client ID and secret are required");
		}
		PayPalClient.Credentials credentials;
		try {
			credentials = parse(plainConfig);
		} catch (ApiException e) {
			throw new ApiException(HttpStatus.BAD_REQUEST, e.getMessage());
		}
		paypal.verify(credentials);
	}

	private PayPalClient.Credentials credentials(Client client) {
		String encrypted = methods.findByClientIdAndPaymentMethodCode(client.getId(), CODE)
				.map(ClientPaymentMethod::getConfigEncrypted).orElse(null);
		if (encrypted == null) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Merchant has not configured PayPal credentials");
		}
		return parse(crypto.decrypt(encrypted));
	}

	private PayPalClient.Credentials parse(String plain) {
		PayPalClient.Credentials parsed;
		try {
			parsed = json.readValue(plain, PayPalClient.Credentials.class);
		} catch (RuntimeException e) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "PayPal credentials are not valid");
		}
		if (parsed == null || parsed.clientId() == null || parsed.clientId().isBlank()
				|| parsed.secret() == null || parsed.secret().isBlank()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "PayPal credentials are incomplete");
		}
		return new PayPalClient.Credentials(parsed.clientId().trim(), parsed.secret().trim());
	}

	private static boolean isPayPalUrl(String url) {
		try {
			URI uri = URI.create(url);
			return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
					&& uri.getUserInfo() == null && uri.getHost().endsWith("paypal.com");
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	private Transaction lock(UUID id) {
		return transactions.findForPaymentStart(id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));
	}

	private record Prepared(PayPalClient.Credentials credentials, BigDecimal amount, CheckoutRedirect redirect) {}

	private record Poll(String orderId, Instant expiresAt, PayPalClient.Credentials credentials) {}
}