package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import psp.common.ApiException;
import psp.integration.acquirer.AcquirerClient;
import psp.model.TransactionStatus;
import psp.repository.TransactionRepository;

import java.time.Instant;
import java.util.UUID;

/** Returns the whole amount of a paid transaction through the method it was paid with. */
@Service
public class RefundService {

    private final PaymentService payments;
    private final TransactionRepository transactions;
    private final AcquirerClient bank;
    private final AuditService audit;
    private final TransactionTemplate transaction;

    public RefundService(PaymentService payments, TransactionRepository transactions, AcquirerClient bank,
                         AuditService audit, PlatformTransactionManager manager) {
        this.payments = payments;
        this.transactions = transactions;
        this.bank = bank;
        this.audit = audit;
        transaction = new TransactionTemplate(manager);
    }

    public Refund refund(String merchantId, String apiKey, String merchantOrderId) {
        UUID clientId = payments.authenticate(merchantId, apiKey).getId();
        Charge charge = transaction.execute(status -> {
            var payment = transactions.findByClientIdAndMerchantOrderId(clientId, merchantOrderId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction does not exist"));
            if (payment.getStatus() != TransactionStatus.SUCCESS) {
                throw new ApiException(HttpStatus.CONFLICT, "Transaction was not paid");
            }
            return new Charge(payment.getId(), payment.getPaymentMethod().getCode(), payment.getBankPaymentId(),
                    payment.getRefundedAt());
        });
        if (charge.refundedAt() != null) {
            return new Refund(charge.id(), charge.refundedAt());
        }
        // The provider is asked outside a database transaction; after a lost answer the merchant repeats the request.
        Instant refundedAt = switch (charge.method()) {
            case "CARD", "QR" -> bank.refund(charge.bankPaymentId());
            default -> throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "Refund is not implemented for " + charge.method());
        };
        transaction.executeWithoutResult(status -> {
            var payment = transactions.findForPaymentStart(charge.id()).orElseThrow();
            if (payment.getRefundedAt() == null) {
                payment.recordRefund(refundedAt);
                audit.log(merchantId, "PAYMENT_REFUNDED", charge.id().toString(), true, charge.method());
            }
        });
        return new Refund(charge.id(), refundedAt);
    }

    private record Charge(UUID id, String method, UUID bankPaymentId, Instant refundedAt) {}

    public record Refund(UUID transactionId, Instant refundedAt) {}
}
