package bank.acquirer;

import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Component
class FundsReservation {

    private final JdbcClient jdbc;
    private final Clock clock;

    private final ApplicationEventPublisher events;

    FundsReservation(JdbcClient jdbc, Clock clock, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.events = events;
    }

    /**
     * Reserves funds on the account when present and records a single final result for the payment.
     * The caller holds the payment row lock, so it must already be inside a transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentResult reserve(AcquirerPayment payment, UUID accountId, BigDecimal amount) {
        if (accountId != null) {
            jdbc.sql("SELECT id FROM bank_accounts WHERE id = ? FOR UPDATE")
                    .param(accountId).query(UUID.class).single();
        }
        // Check expiry after the account lock, because another reservation may have held it.
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (payment.expiredAt(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Payment request expired");
        }
        boolean reserved = accountId != null && jdbc.sql("""
                UPDATE bank_accounts SET available_rsd = available_rsd - ?
                WHERE id = ? AND available_rsd >= ?
                """).params(amount, accountId, amount).update() == 1;
        if (reserved && payment.recipientAccount() != null) {
            jdbc.sql("""
                    INSERT INTO merchant_account_balances (account_number, received_rsd) VALUES (?, ?)
                    ON CONFLICT (account_number) DO UPDATE
                    SET received_rsd = merchant_account_balances.received_rsd + EXCLUDED.received_rsd
                    """).params(payment.recipientAccount(), amount).update();
        }
        var result = new PaymentResult(accountId, UUID.randomUUID(), reserved ? "SUCCESS" : "FAILED", now);
        jdbc.sql("""
                INSERT INTO payment_results
                    (payment_id, account_id, global_transaction_id, result, decided_at, amount_rsd)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(payment.id(), accountId, result.globalTransactionId(), result.status(),
                Timestamp.from(now), amount).update();
        events.publishEvent(new Decided(payment.id()));
        return result;
    }

    record Decided(UUID paymentId) {}
}
