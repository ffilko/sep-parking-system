package psp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import psp.common.ApiException;
import psp.integration.acquirer.AcquirerClient;
import psp.integration.acquirer.AcquirerClient.PaymentRequest;
import psp.integration.acquirer.AcquirerClient.PaymentResponse;
import psp.integration.parking.ParkingCallbackClient;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.TransactionRepository;
import psp.security.CryptoService;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

@Service
public class BankPaymentReconciliation {

    private static final Logger log = LoggerFactory.getLogger(BankPaymentReconciliation.class);
    private static final PageRequest BATCH = PageRequest.of(0, 100);

    private final TransactionRepository transactions;
    private final AcquirerClient bank;
    private final ParkingCallbackClient parking;
    private final CryptoService crypto;
    private final AuditService audit;
    private final TransactionTemplate transaction;

    public BankPaymentReconciliation(TransactionRepository transactions, AcquirerClient bank,
                                   ParkingCallbackClient parking, CryptoService crypto, AuditService audit,
                                   PlatformTransactionManager manager) {
        this.transactions = transactions;
        this.bank = bank;
        this.parking = parking;
        this.crypto = crypto;
        this.audit = audit;
        transaction = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelayString = "${psp.bank.poll-delay-ms:5000}")
    public void pollBank() {
        if (!bank.configured()) {
            return;
        }
        inParallel(transactions.dueBankPolls(TransactionStatus.IN_PROGRESS, Instant.now(), BATCH), id -> {
            try {
                Poll poll = transaction.execute(status -> claimPoll(id));
                if (poll != null) {
                    PaymentResponse response = poll.bankId() == null
                            ? bank.recover(poll.recovery()) : bank.status(poll.bankId());
                    transaction.executeWithoutResult(status -> applyBankResult(id, poll, response));
                }
            } catch (RuntimeException exception) {
                log.warn("Bank payment status will be checked again for {} ({})", id, exception.getClass().getSimpleName());
            }
        });
    }

    // One slow answer must not hold back the rest of the batch.
    private static void inParallel(List<UUID> ids, Consumer<UUID> work) {
        if (ids.isEmpty()) {
            return;
        }
        var workers = Executors.newFixedThreadPool(Math.min(ids.size(), 20));
        try {
            CompletableFuture.allOf(ids.stream().map(id -> CompletableFuture.runAsync(() -> work.accept(id), workers))
                    .toArray(CompletableFuture[]::new)).join();
        } finally {
            workers.shutdown();
        }
    }

    void refreshForReturn(UUID id, UUID bankId) {
        try {
            var poll = new Poll(bankId, null);
            PaymentResponse response = bank.status(bankId);
            transaction.executeWithoutResult(status -> applyBankResult(id, poll, response));
        } catch (RuntimeException exception) {
            log.warn("Bank status unavailable during parking return for {} ({})", id, exception.getClass().getSimpleName());
        }
    }

    // The bank reported a decision on its own; it passes the same checks as an answer to a poll.
    public void applyBankReport(PaymentResponse report) {
        UUID id = report.pspTransactionId();
        if (id == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bank report has no transaction");
        }
        try {
            transaction.executeWithoutResult(status -> {
                var payment = transactions.findForPaymentStart(id).filter(found -> found.getBankStan() != null)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Bank payment does not exist"));
                // Until the PSP has stored the bank's first answer, only polling may complete the transaction.
                if (payment.getBankPaymentId() == null) {
                    throw new ApiException(HttpStatus.CONFLICT, "Bank payment is not yet confirmed");
                }
                applyBankResult(id, new Poll(payment.getBankPaymentId(), null), report);
            });
        } catch (IllegalStateException exception) {
            throw new ApiException(HttpStatus.CONFLICT, "Bank report does not match the transaction");
        }
    }

    private Poll claimPoll(UUID id) {
        var payment = lock(id);
        Instant now = Instant.now();
        if (payment.getStatus() != TransactionStatus.IN_PROGRESS
                || (payment.getBankPollAfter() != null && now.isBefore(payment.getBankPollAfter()))) {
            return null;
        }
        payment.scheduleBankPoll(now.plusSeconds(10));
        UUID bankId = payment.getBankPaymentId();
        return new Poll(bankId, bankId == null ? BankPaymentStartService.bankRequest(payment) : null);
    }

    private void applyBankResult(UUID id, Poll poll, PaymentResponse response) {
        var payment = lock(id);
        if (payment.getStatus() != TransactionStatus.IN_PROGRESS) {
            return;
        }
        Instant now = Instant.now();
        UUID existingBankId = payment.getBankPaymentId();
        if (poll.recovery() != null && response == null) {
            if (existingBankId == null && !now.isBefore(poll.recovery().expiresAt())) {
                payment.recordBankResult(TransactionStatus.EXPIRED, null, null, now);
                audit.logPaymentFinalized(payment);
            }
            return;
        }
        if (response == null || !id.equals(response.pspTransactionId())
                || (existingBankId != null && !existingBankId.equals(response.paymentId()))
                || !payment.getBankStan().equals(response.stan()) || response.amountRsd() == null
                || (existingBankId != null && (payment.getBankAmountRsd() == null
                || response.amountRsd().compareTo(payment.getBankAmountRsd()) != 0))
                || response.originalAmount() == null || response.originalAmount().compareTo(payment.getAmount()) != 0
                || !payment.getCurrency().equals(response.originalCurrency())
                || !payment.getExpiresAt().truncatedTo(ChronoUnit.MICROS).equals(response.expiresAt())
                || response.status() == null) {
            throw new IllegalStateException("Bank status did not match the payment request");
        }
        TransactionStatus outcome = switch (response.status()) {
            case "PENDING" -> null;
            case "SUCCESS" -> TransactionStatus.SUCCESS;
            case "FAILED" -> TransactionStatus.FAILED;
            case "EXPIRED" -> TransactionStatus.EXPIRED;
            default -> throw new IllegalStateException("Unrecognized bank status");
        };
        if (outcome != null && outcome != TransactionStatus.EXPIRED && (response.globalTransactionId() == null
                || response.acquirerTimestamp() == null || !response.acquirerTimestamp().isBefore(response.expiresAt()))) {
            throw new IllegalStateException("Bank did not provide a valid decision");
        }
        if (outcome == TransactionStatus.EXPIRED && now.isBefore(response.expiresAt())) {
            throw new IllegalStateException("Bank returned expiry before the payment deadline");
        }
        if (existingBankId == null) {
            payment.attachBankPayment(response.paymentId(), response.paymentUrl().toString(), response.amountRsd());
        }
        if (outcome != null) {
            payment.recordBankResult(outcome, response.globalTransactionId(), response.acquirerTimestamp(), now);
            audit.logPaymentFinalized(payment);
        }
    }

    @Scheduled(fixedDelayString = "${psp.bank.callback-delay-ms:1000}")
    public void notifyParking() {
        if (!parking.configured()) {
            return;
        }
        inParallel(transactions.dueCallbacks(Instant.now(), BATCH), id -> {
            try {
                Callback callback = transaction.execute(status -> claimCallback(id));
                if (callback != null) {
                    parking.deliver(crypto.decrypt(callback.encryptedSecret()), callback.result());
                    transaction.executeWithoutResult(status -> lock(id).completeCallback(Instant.now()));
                }
            } catch (RuntimeException exception) {
                log.warn("Parking callback was not acknowledged for {} ({})", id, exception.getClass().getSimpleName());
            }
        });
    }

    private Callback claimCallback(UUID id) {
        var payment = lock(id);
        Instant now = Instant.now();
        if (payment.getCallbackDeliveredAt() != null || payment.getCallbackAfter() == null
                || now.isBefore(payment.getCallbackAfter())) {
            return null;
        }
        payment.scheduleCallback(now.plusSeconds(30));
        var client = payment.getClient();
        if (!parking.accepts(client.getNotificationUrl())) {
            return null;
        }
        String outcome = payment.getStatus() == TransactionStatus.SUCCESS ? "SUCCESS" : "FAILED";
        String reference = payment.getMerchantOrderId();
        boolean legacy = reference.matches("[1-9][0-9]{0,18}");
        var result = new ParkingCallbackClient.Result(legacy ? Long.valueOf(reference) : null, id,
                outcome, payment.getAmount(), payment.getCurrency(), legacy ? null : UUID.fromString(reference),
                payment.getDecidedAt());
        return new Callback(client.getCallbackSecretEncrypted(), result);
    }

    private Transaction lock(UUID id) {
        return transactions.findForPaymentStart(id).orElseThrow();
    }

    private record Callback(String encryptedSecret, ParkingCallbackClient.Result result) {}
    private record Poll(UUID bankId, PaymentRequest recovery) {}
}
