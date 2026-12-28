package psp.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import psp.common.ApiException;
import psp.dto.PaymentInitRequest;
import psp.dto.PaymentInitResponse;
import psp.dto.PaymentPageResponse;
import psp.model.Client;
import psp.model.ClientPaymentMethod;
import psp.model.PaymentMethod;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.ClientRepository;
import psp.repository.TransactionRepository;
import psp.security.CredentialGenerator;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class PaymentService {

	private final ClientRepository clients;
	private final TransactionRepository transactions;
	private final ClientPaymentMethodRepository clientMethods;
	private final CredentialGenerator credentials;
	private final AuditService audit;
	private final String frontendUrl;
	private final Duration pageTtl;

	public PaymentService(ClientRepository clients, TransactionRepository transactions,
	                      ClientPaymentMethodRepository clientMethods, CredentialGenerator credentials,
	                      AuditService audit,
	                      @Value("${psp.public.frontend-url:https://localhost:5174}") String frontendUrl,
	                      @Value("${psp.payment.page-ttl-minutes:15}") long ttlMinutes) {
		this.clients = clients;
		this.transactions = transactions;
		this.clientMethods = clientMethods;
		this.credentials = credentials;
		this.audit = audit;
		this.frontendUrl = frontendUrl;
		this.pageTtl = Duration.ofMinutes(ttlMinutes);
	}

	@Transactional(noRollbackFor = ApiException.class)
	public PaymentInitResponse init(String merchantId, String apiKey, PaymentInitRequest req) {
		Client client = authenticate(merchantId, apiKey);

		Transaction existing = transactions
				.findByClientIdAndMerchantOrderId(client.getId(), req.merchantOrderId()).orElse(null);

		if (existing != null) {
			if (existing.getAmount().compareTo(req.amount()) != 0
					|| !existing.getCurrency().equals(req.currency())) {
				audit.log(merchantId, "TRANSACTION_INIT_REJECTED", existing.getId().toString(), false,
						"Amount or currency differs from the initial request");
				throw new ApiException(HttpStatus.CONFLICT,
						"A transaction with this merchantOrderId already exists with a different amount or currency");
			}
			if (hasStartedPayment(existing) && Instant.now().isBefore(existing.getExpiresAt())) {
				return response(existing);
			}
			if (existing.getStatus() != TransactionStatus.CREATED) {
				throw new ApiException(HttpStatus.CONFLICT, "Transaction has already been processed");
			}

			existing.setExpiresAt(Instant.now().plus(pageTtl));
			return response(transactions.save(existing));
		}

		Transaction tx = transactions.save(new Transaction(client, req.merchantOrderId(),
				req.merchantTimestamp(), req.amount(), req.currency(), Instant.now().plus(pageTtl)));
		audit.log(merchantId, "TRANSACTION_INITIALIZED", tx.getId().toString(), true, null);
		return response(tx);
	}

	@Transactional(readOnly = true)
	public PaymentPageResponse page(UUID id) {
		Transaction tx = transactions.findById(id)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));

		if (tx.getStatus() != TransactionStatus.CREATED && !hasStartedPayment(tx)) {
			throw new ApiException(HttpStatus.CONFLICT, "Transaction has already been processed");
		}
		if (tx.getExpiresAt().isBefore(Instant.now())) {
			throw new ApiException(HttpStatus.GONE, "Payment page has expired");
		}

		var startedMethod = hasStartedPayment(tx) ? pageMethod(tx.getPaymentMethod()) : null;
		var methods = clientMethods.findByClientId(tx.getClient().getId()).stream()
				.filter(ClientPaymentMethod::isActive)
				.filter(c -> c.getPaymentMethod().isActive())
				.map(c -> pageMethod(c.getPaymentMethod()))
				.toList();

		return new PaymentPageResponse(tx.getId(), tx.getClient().getName(), tx.getAmount(),
				tx.getCurrency(), tx.getExpiresAt(), methods, startedMethod);
	}

	private PaymentPageResponse.Method pageMethod(PaymentMethod method) {
		return new PaymentPageResponse.Method(method.getCode(), method.getName());
	}

	Client authenticate(String merchantId, String apiKey) {
		Client client = clients.findByMerchantId(merchantId).orElse(null);
		boolean ok = client != null && client.isActive()
				&& credentials.matches(apiKey, client.getApiKeyHash());
		if (!ok) {
			audit.log(merchantId, "API_AUTH_FAILED", null, false, null);
			throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid merchant credentials");
		}
		return client;
	}

	private PaymentInitResponse response(Transaction tx) {
		return new PaymentInitResponse(tx.getId(), frontendUrl + "/pay/" + tx.getId(), tx.getExpiresAt());
	}

	private boolean hasStartedPayment(Transaction tx) {
		return tx.getStatus() == TransactionStatus.IN_PROGRESS && (tx.getBankStan() != null || tx.getCryptoReference() != null);
	}
}
