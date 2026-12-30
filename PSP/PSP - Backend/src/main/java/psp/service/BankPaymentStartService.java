package psp.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import psp.common.ApiException;
import psp.integration.acquirer.AcquirerClient;
import psp.integration.acquirer.AcquirerClient.PaymentRequest;
import psp.integration.acquirer.AcquirerClient.PaymentResponse;
import psp.model.ClientPaymentMethod;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.TransactionRepository;

import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class BankPaymentStartService {

    // Both go through the bank in the same way; only the bank page differs.
    private static final Set<String> BANK_METHODS = Set.of("QR", "CARD");

    private final TransactionRepository transactions;
    private final ClientPaymentMethodRepository methods;
    private final AcquirerClient bank;
    private final BankPaymentReconciliation reconciliation;
    private final AuditService audit;
    private final TransactionTemplate transaction;
    private final URI parkingOrderBase;

    public BankPaymentStartService(TransactionRepository transactions, ClientPaymentMethodRepository methods,
                                 AcquirerClient bank, BankPaymentReconciliation reconciliation,
                                 AuditService audit, PlatformTransactionManager manager,
                                 @Value("${psp.parking.return-base-url}") URI parkingOrderBase) {
        this.transactions = transactions;
        this.methods = methods;
        this.bank = bank;
        this.reconciliation = reconciliation;
        this.audit = audit;
        this.transaction = new TransactionTemplate(manager);
        if (!"https".equalsIgnoreCase(parkingOrderBase.getScheme()) || parkingOrderBase.getHost() == null
                || parkingOrderBase.getUserInfo() != null || parkingOrderBase.getRawQuery() != null
                || parkingOrderBase.getRawFragment() != null) {
            throw new IllegalArgumentException("Configure an HTTPS parking order base URL");
        }
        this.parkingOrderBase = parkingOrderBase;
    }

    public URI parkingReturn(UUID id) {
        UUID pendingBankId = transaction.execute(status -> {
            var payment = findReturnPayment(id);
            var client = payment.getClient();
            if (payment.getStatus() == TransactionStatus.IN_PROGRESS
                    && (client.getSuccessUrl() != null || client.getFailedUrl() != null)) {
                return payment.getBankPaymentId();
            }
            return null;
        });
        if (pendingBankId != null) {
            reconciliation.refreshForReturn(id, pendingBankId);
        }
        return transaction.execute(status -> returnLocation(findReturnPayment(id)));
    }

    private Transaction findReturnPayment(UUID id) {
        var payment = transactions.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));
        String reference = payment.getMerchantOrderId();
        boolean legacy = reference.matches("[1-9][0-9]{0,18}");
        if (payment.getCryptoReference() != null && payment.getPaymentMethod() != null
                && "CRYPTO".equals(payment.getPaymentMethod().getCode())
                && (legacy || reference.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))) {
            return payment;
        }
        if (payment.getPaymentMethod() != null && "PAYPAL".equals(payment.getPaymentMethod().getCode())
            && (legacy || reference.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))) {
            return payment;
        }
        if (payment.getBankPaymentId() == null || payment.getPaymentMethod() == null
                || !BANK_METHODS.contains(payment.getPaymentMethod().getCode())
                || (!legacy && !reference.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Parking return is unavailable");
        }
        bank.merchantIdFor(payment.getClient().getMerchantId());
        return payment;
    }

    private URI returnLocation(Transaction payment) {
        var client = payment.getClient();
        String configured = switch (payment.getStatus()) {
            case SUCCESS -> client.getSuccessUrl();
            case FAILED, EXPIRED -> client.getFailedUrl();
            case ERROR -> client.getErrorUrl();
            case CREATED, IN_PROGRESS -> null;
        };
        URI destination = configuredReturn(configured, payment.getMerchantOrderId());
        if (destination != null) {
            return destination;
        }
        return UriComponentsBuilder.fromUri(parkingOrderBase)
                .pathSegment(payment.getMerchantOrderId())
                .build().toUri();
    }

    private URI configuredReturn(String configured, String orderId) {
        if (configured == null || configured.isBlank()) {
            return null;
        }
        try {
            URI destination = URI.create(configured.replace("{merchantOrderId}", orderId));
            if ("https".equalsIgnoreCase(destination.getScheme()) && destination.getHost() != null
                    && destination.getUserInfo() == null) {
                return destination;
            }
        } catch (IllegalArgumentException ignored) {
            // Older client configurations can contain malformed URLs.
        }
        return null;
    }

    public CheckoutRedirect start(UUID id, String method) {
        if (method == null || !BANK_METHODS.contains(method)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Payment method is not implemented");
        }
        Checkout checkout = transaction.execute(status -> prepare(id, method));
        if (checkout.redirect() != null) {
            return checkout.redirect();
        }
        PaymentResponse response;
        try {
            response = bank.create(checkout.request());
        } catch (ApiException exception) {
            if (exception.getStatus() == HttpStatus.UNPROCESSABLE_CONTENT) {
                CheckoutRedirect redirect = transaction.execute(status -> rejectStart(id));
                if (redirect != null) {
                    return redirect;
                }
            }
            throw exception;
        }
        return transaction.execute(status -> saveResponse(id, response));
    }

    // The bank can never accept this request, so waiting for the deadline would only keep the buyer locked.
    private CheckoutRedirect rejectStart(UUID id) {
        Transaction payment = lock(id);
        if (payment.getStatus() != TransactionStatus.IN_PROGRESS || payment.getBankPaymentId() != null) {
            return null;
        }
        payment.recordBankResult(TransactionStatus.ERROR, null, null, Instant.now());
        audit.logPaymentFinalized(payment);
        return new CheckoutRedirect(returnLocation(payment), payment.getExpiresAt());
    }

    private Checkout prepare(UUID id, String method) {
        Transaction payment = lock(id);
        if (!Instant.now().isBefore(payment.getExpiresAt())) {
            throw new ApiException(HttpStatus.GONE, "Payment page has expired");
        }
        if (!payment.getClient().isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Merchant is inactive");
        }
        String merchant = bank.merchantIdFor(payment.getClient().getMerchantId());
        if (payment.getStatus() == TransactionStatus.IN_PROGRESS && payment.getBankStan() != null) {
            // One transaction is one bank payment, so its method cannot change after the start.
            if (!method.equals(payment.getPaymentMethod().getCode())) {
                throw new ApiException(HttpStatus.CONFLICT, "Payment was already started with another method");
            }
            if (payment.getBankPaymentUrl() != null) {
                return new Checkout(null, new CheckoutRedirect(URI.create(payment.getBankPaymentUrl()), payment.getExpiresAt()));
            }
            return new Checkout(bankRequest(payment), null);
        }
        if (payment.getStatus() != TransactionStatus.CREATED) {
            throw new ApiException(HttpStatus.CONFLICT, "Transaction is already being processed");
        }
        var chosen = methods.findByClientId(payment.getClient().getId()).stream()
                .filter(ClientPaymentMethod::isActive)
                .map(ClientPaymentMethod::getPaymentMethod)
                .filter(candidate -> candidate.isActive() && method.equals(candidate.getCode()))
                .findFirst().orElseThrow(() ->
                        new ApiException(HttpStatus.FORBIDDEN, method + " is not enabled for this merchant"));
        if (payment.getAmount().stripTrailingZeros().scale() > 2
                || payment.getAmount().precision() - payment.getAmount().scale() > 12) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Amount is outside the bank payment range");
        }
        String recipientAccount = payment.getClient().getBankAccount();
        if (recipientAccount == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Merchant must configure a bank account");
        }
        String stan = String.format(Locale.ROOT, "%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        payment.startBankPayment(merchant, stan, Instant.now().truncatedTo(ChronoUnit.MICROS), recipientAccount);
        payment.setPaymentMethod(chosen);
        payment.setStatus(TransactionStatus.IN_PROGRESS);
        return new Checkout(bankRequest(payment), null);
    }

    static PaymentRequest bankRequest(Transaction payment) {
        return new PaymentRequest(payment.getId(), payment.getBankMerchantId(), payment.getBankStan(),
                payment.getBankPspTimestamp(), payment.getAmount().stripTrailingZeros(), payment.getCurrency(),
                payment.getExpiresAt().truncatedTo(ChronoUnit.MICROS), payment.getPaymentMethod().getCode(),
                payment.getBankRecipientAccount());
    }

    private CheckoutRedirect saveResponse(UUID id, PaymentResponse response) {
        Transaction payment = lock(id);
        if (payment.getStatus() != TransactionStatus.IN_PROGRESS ||
                (payment.getBankPaymentId() != null && !payment.getBankPaymentId().equals(response.paymentId()))) {
            throw new ApiException(HttpStatus.CONFLICT, "Bank response conflicts with the payment state");
        }
        payment.attachBankPayment(response.paymentId(), response.paymentUrl().toString(), response.amountRsd());
        return new CheckoutRedirect(response.paymentUrl(), response.expiresAt());
    }

    private Transaction lock(UUID id) {
        return transactions.findForPaymentStart(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));
    }

    private record Checkout(PaymentRequest request, CheckoutRedirect redirect) {}

    public record CheckoutRedirect(URI paymentUrl, Instant expiresAt) {}
}
