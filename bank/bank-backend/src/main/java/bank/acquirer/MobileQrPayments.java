package bank.acquirer;

import bank.qr.IpsQrCodec;
import bank.qr.IpsQrPayload;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
class MobileQrPayments {

    private final JdbcClient jdbc;
    private final AcquirerPaymentRepository payments;
    private final Clock clock;
    private final IpsQrCodec codec = new IpsQrCodec();

    MobileQrPayments(JdbcClient jdbc, AcquirerPaymentRepository payments, Clock clock) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.clock = clock;
    }

    Preview resolve(String content, UUID accountId) {
        IpsQrPayload payload = decode(content);
        var payment = payments.findByQrContent(codec.encode(payload))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "QR payment is unknown"));
        requirePending(payment);
        BigDecimal available = jdbc.sql("SELECT available_rsd FROM bank_accounts WHERE id = ?")
                .param(accountId).query(BigDecimal.class).single();
        return new Preview(payment.id(), payload.recipient(), payload.amountRsd(), available, payment.expiresAt());
    }

    @Transactional
    public QrPaymentResult confirm(UUID id, String content, UUID accountId) {
        IpsQrPayload payload = decode(content);
        var payment = payments.lock(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment request not found"));
        if (!payment.qrContent().equals(codec.encode(payload))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "QR does not match the payment");
        }

        var previous = payments.findResult(id);
        if (previous.isPresent()) {
            return forAccount(previous.get(), accountId);
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (payment.expiredAt(now)) {
            throw expired();
        }
        // Lock the payer before checking expiry again in case another reservation held the account lock.
        jdbc.sql("SELECT id FROM bank_accounts WHERE id = ? FOR UPDATE")
                .param(accountId).query(UUID.class).single();
        now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (payment.expiredAt(now)) {
            throw expired();
        }
        BigDecimal amount = payload.amountRsd();
        int reserved = jdbc.sql("""
                UPDATE bank_accounts SET available_rsd = available_rsd - ?
                WHERE id = ? AND available_rsd >= ?
                """).params(amount, accountId, amount).update();
        var result = new QrPaymentResult(accountId, UUID.randomUUID(), reserved == 1 ? "SUCCESS" : "FAILED", now);
        jdbc.sql("""
                INSERT INTO qr_payment_results
                    (payment_id, account_id, global_transaction_id, result, decided_at, amount_rsd)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(id, accountId, result.globalTransactionId(), result.status(), Timestamp.from(now), amount).update();
        return result;
    }

    QrPaymentResult result(UUID id, UUID accountId) {
        return forAccount(payments.findResult(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment result not found")), accountId);
    }

    private QrPaymentResult forAccount(QrPaymentResult result, UUID accountId) {
        if (!result.accountId().equals(accountId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment result not found");
        }
        return result;
    }

    private IpsQrPayload decode(String content) {
        try {
            return codec.decode(content);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid IPS QR content");
        }
    }

    private void requirePending(AcquirerPayment payment) {
        if (payments.findResult(payment.id()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment has already been processed");
        }
        if (payment.expiredAt(clock.instant())) {
            throw expired();
        }
    }

    private ResponseStatusException expired() {
        return new ResponseStatusException(HttpStatus.GONE, "Payment request expired");
    }

    record Preview(UUID paymentId, String recipient, BigDecimal amountRsd, BigDecimal availableRsd, Instant expiresAt) {}
}
