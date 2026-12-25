package crypto.payment;

import crypto.blockchain.CryptoTransactionRepository;
import crypto.blockchain.CryptoTransactionStatus;
import crypto.blockchain.SepoliaClient;
import crypto.blockchain.SepoliaClient.Evidence;
import crypto.config.CryptoProperties;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

import static crypto.payment.CryptoPaymentStatus.*;

@Component
public class PaymentMonitor {
    private final CryptoPaymentRepository payments;
    private final CryptoTransactionRepository transfers;
    private final CheckoutService checkout;
    private final SepoliaClient rpc;
    private final TransactionTemplate transaction;
    private final CryptoProperties properties;

    public PaymentMonitor(CryptoPaymentRepository payments, CryptoTransactionRepository transfers,
                          CheckoutService checkout, SepoliaClient rpc, PlatformTransactionManager manager,
                          CryptoProperties properties) {
        this.payments = payments;
        this.transfers = transfers;
        this.checkout = checkout;
        this.rpc = rpc;
        this.transaction = new TransactionTemplate(manager);
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${crypto.ethereum.poll-interval}")
    public void poll() {
        for (UUID id : payments.dueForExpiry(Instant.now(), PageRequest.of(0, 50))) {
            transaction.executeWithoutResult(s -> payments.findForUpdate(id)
                    .filter(p -> p.getStatus() == WAITING_FOR_PAYMENT)
                    .ifPresent(p -> checkout.change(p, EXPIRED, null)));
        }
        for (UUID id : transfers.dueChecks()) {
            try {
                var transfer = transfers.findById(id).orElseThrow();
                Evidence evidence = rpc.inspect(transfer.getTransactionHash());
                transaction.executeWithoutResult(s -> apply(id, transfer.getPayment().getId(), evidence));
            } catch (RuntimeException e) {
                LoggerFactory.getLogger(getClass()).warn("Retrying verification {} ({})", id, e.getClass().getSimpleName());
                transaction.executeWithoutResult(s -> transfers.findById(id)
                        .ifPresent(t -> t.defer(Instant.now().plusSeconds(30))));
            }
        }
    }

    static CryptoPaymentStatus evaluate(CryptoPayment p, Evidence e, Instant now) {
        if (e == null) return now.isAfter(p.getExpiresAt().plusSeconds(600)) ? MANUAL_REVIEW : SUBMITTED;
        if (e.chain() != p.getChainId() || !p.getRecipientAddress().equalsIgnoreCase(e.recipient())
                || !("0x".equals(e.input()) || p.transferData().equalsIgnoreCase(e.input()))
                || e.timestamp().isBefore(p.getCreatedAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS))) {
            return FAILED;
        }
        if (e.confirmations() < p.getRequiredConfirmations()) return CONFIRMING;
        if (!e.success()) return FAILED;
        return e.timestamp().isBefore(p.getExpiresAt()) && p.getExpectedAmountWei().equals(e.value())
                ? SUCCESS : MANUAL_REVIEW;
    }

    private void apply(UUID id, UUID paymentId, Evidence evidence) {
        var payment = payments.findForUpdate(paymentId).orElseThrow();
        var transfer = transfers.findById(id).orElseThrow();
        if (transfer.getStatus() != CryptoTransactionStatus.PENDING
                && transfer.getStatus() != CryptoTransactionStatus.CONFIRMING) return;
        var next = evaluate(payment, evidence, Instant.now());
        if (payment.getStatus() == EXPIRED && next != SUBMITTED && next != CONFIRMING) next = MANUAL_REVIEW;
        transfer.defer(Instant.now().plus(properties.ethereum().pollInterval()));
        transfer.record(evidence, switch (next) {
            case SUCCESS -> CryptoTransactionStatus.CONFIRMED;
            case CONFIRMING -> CryptoTransactionStatus.CONFIRMING;
            case SUBMITTED -> CryptoTransactionStatus.PENDING;
            case FAILED -> evidence.success() ? CryptoTransactionStatus.INVALID : CryptoTransactionStatus.FAILED;
            default -> CryptoTransactionStatus.INVALID;
        });
        if (payment.getStatus() != EXPIRED || next == MANUAL_REVIEW) {
            checkout.change(payment, next, transfer.getTransactionHash());
        }
    }
}
