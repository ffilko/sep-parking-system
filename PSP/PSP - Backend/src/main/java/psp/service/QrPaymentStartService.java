package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class QrPaymentStartService {

    private final TransactionRepository transactions;
    private final ClientPaymentMethodRepository methods;
    private final AcquirerClient bank;
    private final TransactionTemplate transaction;

    public QrPaymentStartService(TransactionRepository transactions, ClientPaymentMethodRepository methods,
                                 AcquirerClient bank, PlatformTransactionManager manager) {
        this.transactions = transactions;
        this.methods = methods;
        this.bank = bank;
        this.transaction = new TransactionTemplate(manager);
    }

    public CheckoutRedirect start(UUID id, String method) {
        if (!"QR".equals(method)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Payment method is not implemented");
        }
        Checkout checkout = transaction.execute(status -> prepare(id));
        if (checkout.redirect() != null) {
            return checkout.redirect();
        }
        PaymentResponse response = bank.create(checkout.request());
        return transaction.execute(status -> saveResponse(id, response));
    }

    private Checkout prepare(UUID id) {
        Transaction payment = lock(id);
        if (!Instant.now().isBefore(payment.getExpiresAt())) {
            throw new ApiException(HttpStatus.GONE, "Payment page has expired");
        }
        if (!payment.getClient().isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Merchant is inactive");
        }
        String merchant = bank.merchantIdFor(payment.getClient().getMerchantId());
        if (payment.getStatus() == TransactionStatus.IN_PROGRESS && payment.getBankStan() != null) {
            if (payment.getBankPaymentUrl() != null) {
                return new Checkout(null, new CheckoutRedirect(URI.create(payment.getBankPaymentUrl()), payment.getExpiresAt()));
            }
            return new Checkout(bankRequest(payment), null);
        }
        if (payment.getStatus() != TransactionStatus.CREATED) {
            throw new ApiException(HttpStatus.CONFLICT, "Transaction is already being processed");
        }
        var qr = methods.findByClientId(payment.getClient().getId()).stream()
                .filter(ClientPaymentMethod::isActive)
                .map(ClientPaymentMethod::getPaymentMethod)
                .filter(candidate -> candidate.isActive() && "QR".equals(candidate.getCode()))
                .findFirst().orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "QR is not enabled for this merchant"));
        if (!"RSD".equals(payment.getCurrency()) || payment.getAmount().stripTrailingZeros().scale() > 2
                || payment.getAmount().precision() - payment.getAmount().scale() > 12) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Bank currently requires a valid RSD amount");
        }
        String stan = String.format(Locale.ROOT, "%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        payment.startBankPayment(merchant, stan, Instant.now().truncatedTo(ChronoUnit.MICROS));
        payment.setPaymentMethod(qr);
        payment.setStatus(TransactionStatus.IN_PROGRESS);
        return new Checkout(bankRequest(payment), null);
    }

    private PaymentRequest bankRequest(Transaction payment) {
        return new PaymentRequest(payment.getId(), payment.getBankMerchantId(), payment.getBankStan(),
                payment.getBankPspTimestamp(), payment.getAmount().stripTrailingZeros(), payment.getCurrency(),
                payment.getExpiresAt().truncatedTo(ChronoUnit.MICROS), "QR");
    }

    private CheckoutRedirect saveResponse(UUID id, PaymentResponse response) {
        Transaction payment = lock(id);
        if (payment.getStatus() != TransactionStatus.IN_PROGRESS ||
                (payment.getBankPaymentId() != null && !payment.getBankPaymentId().equals(response.paymentId()))) {
            throw new ApiException(HttpStatus.CONFLICT, "Bank response conflicts with the payment state");
        }
        payment.attachBankPayment(response.paymentId(), response.paymentUrl().toString());
        return new CheckoutRedirect(response.paymentUrl(), response.expiresAt());
    }

    private Transaction lock(UUID id) {
        return transactions.findForPaymentStart(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));
    }

    private record Checkout(PaymentRequest request, CheckoutRedirect redirect) {}

    public record CheckoutRedirect(URI paymentUrl, Instant expiresAt) {}
}
