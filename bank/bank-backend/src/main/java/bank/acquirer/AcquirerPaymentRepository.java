package bank.acquirer;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
class AcquirerPaymentRepository {

    private static final RowMapper<AcquirerPayment> PAYMENT = (row, index) -> new AcquirerPayment(
            row.getObject("id", UUID.class), row.getObject("psp_transaction_id", UUID.class),
            row.getString("merchant_id"), row.getString("stan"), row.getTimestamp("psp_timestamp").toInstant(),
            row.getBigDecimal("amount"), row.getString("currency"),
            row.getTimestamp("expires_at").toInstant(), PaymentMethod.valueOf(row.getString("payment_method")),
            row.getString("qr_content"),
            new ExchangeRates.Quote(row.getBigDecimal("amount_rsd"), row.getBigDecimal("exchange_rate"),
                    row.getString("exchange_source"), publishedAt(row)), row.getString("recipient_account"));

    private static Instant publishedAt(ResultSet row) throws SQLException {
        OffsetDateTime value = row.getObject("exchange_published_at", OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private final JdbcClient jdbc;

    AcquirerPaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<AcquirerPayment> find(UUID id) {
        return jdbc.sql("SELECT * FROM acquirer_payments WHERE id = ?")
                .param(id).query(PAYMENT).optional();
    }

    Optional<AcquirerPayment> findByPspTransaction(UUID id) {
        return jdbc.sql("SELECT * FROM acquirer_payments WHERE psp_transaction_id = ?")
                .param(id).query(PAYMENT).optional();
    }

    void lockPspRequest(UUID id) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")
                .param(id.toString()).query((row, index) -> true).single();
    }

    Optional<AcquirerPayment> findByQrContent(String content) {
        return jdbc.sql("SELECT * FROM acquirer_payments WHERE payment_method = ? AND qr_content = ?")
                .params(PaymentMethod.QR.name(), content).query(PAYMENT).optional();
    }

    Optional<AcquirerPayment> lock(UUID id) {
        return jdbc.sql("SELECT * FROM acquirer_payments WHERE id = ? FOR UPDATE")
                .param(id).query(PAYMENT).optional();
    }

    Optional<PaymentResult> findResult(UUID id) {
        return jdbc.sql("SELECT * FROM payment_results WHERE payment_id = ?")
                .param(id).query((row, index) -> new PaymentResult(row.getObject("account_id", UUID.class),
                        row.getObject("global_transaction_id", UUID.class), row.getString("result"),
                        row.getTimestamp("decided_at").toInstant())).optional();
    }

    int nextReferenceNumber(String terminalId, LocalDate date) {
        return jdbc.sql("""
                INSERT INTO qr_reference_counters (terminal_id, reference_date, last_number)
                VALUES (?, ?, 1)
                ON CONFLICT (terminal_id, reference_date) DO UPDATE
                SET last_number = qr_reference_counters.last_number + 1
                RETURNING last_number
                """).params(terminalId, date).query(Integer.class).single();
    }

    void insertIfAbsent(AcquirerPayment payment) {
        jdbc.sql("""
                INSERT INTO acquirer_payments
                    (id, psp_transaction_id, merchant_id, stan, psp_timestamp, amount, currency, expires_at, payment_method, qr_content,
                     amount_rsd, exchange_rate, exchange_source, exchange_published_at, recipient_account)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """).params(payment.id(), payment.pspTransactionId(), payment.merchantId(), payment.stan(),
                Timestamp.from(payment.pspTimestamp()), payment.amount(), payment.currency(),
                Timestamp.from(payment.expiresAt()), payment.method().name(), payment.qrContent(), payment.quote().amountRsd(),
                payment.quote().rate(), payment.quote().source(),
                payment.quote().publishedAt() == null ? null : Timestamp.from(payment.quote().publishedAt()),
                payment.recipientAccount()).update();
    }
}
