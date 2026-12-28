package bank.acquirer;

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

/** Returns the reserved funds to the account they came from; the reverse of FundsReservation. */
@Service
class PaymentRefunds {

    private final JdbcClient jdbc;
    private final Clock clock;

    PaymentRefunds(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    // Repeating the request is safe: only the first one moves money, every one returns the same time.
    @Transactional
    public Refund refund(UUID paymentId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var charge = jdbc.sql("""
                UPDATE payment_results SET refunded_at = ?
                WHERE payment_id = ? AND result = 'SUCCESS' AND refunded_at IS NULL
                RETURNING account_id, amount_rsd
                """).params(Timestamp.from(now), paymentId)
                .query((row, index) -> new Charge(row.getObject("account_id", UUID.class), row.getBigDecimal("amount_rsd")))
                .optional();
        if (charge.isEmpty()) {
            return jdbc.sql("SELECT refunded_at FROM payment_results WHERE payment_id = ? AND refunded_at IS NOT NULL")
                    .param(paymentId).query(Timestamp.class).optional()
                    .map(refundedAt -> new Refund(paymentId, refundedAt.toInstant()))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Payment was not charged"));
        }
        BigDecimal amount = charge.get().amount();
        jdbc.sql("UPDATE bank_accounts SET available_rsd = available_rsd + ? WHERE id = ?")
                .params(amount, charge.get().accountId()).update();
        jdbc.sql("""
                UPDATE merchant_account_balances SET received_rsd = received_rsd - ?
                WHERE account_number = (SELECT recipient_account FROM acquirer_payments WHERE id = ?)
                """).params(amount, paymentId).update();
        return new Refund(paymentId, now);
    }

    private record Charge(UUID accountId, BigDecimal amount) {}

    record Refund(UUID paymentId, Instant refundedAt) {}
}
