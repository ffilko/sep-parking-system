package crypto.payment;

import crypto.blockchain.SepoliaClient.Evidence;
import crypto.merchant.CryptoMerchant;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

import static crypto.payment.CryptoPaymentStatus.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PaymentMonitorTest {
    private final String address = "0x" + "1".repeat(40);
    private final Instant now = Instant.now().plusSeconds(2);
    private final CryptoPayment payment = new CryptoPayment(
            new CryptoMerchant("PARKING_SERVICE", "Parking", address, 11155111),
            UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64),
            new CryptoPayment.Quote(BigDecimal.ONE, "RSD", BigDecimal.TEN, "TEST",
                    now, BigInteger.TEN, now.plusSeconds(60)), 2);

    private CryptoPaymentStatus check(String recipient, String data, int value, int depth, boolean success, Instant time) {
        return PaymentMonitor.evaluate(payment, new Evidence(11155111, "0x" + "2".repeat(40), recipient,
                BigInteger.valueOf(value), data, 10, "0x" + "a".repeat(64), time, depth, success), time);
    }

    @Test
    void waitsForConfirmationsAndReviewsLateTransfers() {
        String data = payment.transferData();
        assertEquals(SUBMITTED, PaymentMonitor.evaluate(payment, null, now));
        assertEquals(CONFIRMING, check(address, data, 10, 1, true, now));
        assertEquals(SUCCESS, check(address, data, 10, 2, true, now));
        assertEquals(MANUAL_REVIEW, check(address, data, 10, 2, true, payment.getExpiresAt()));
        assertEquals(MANUAL_REVIEW, PaymentMonitor.evaluate(payment, null, now.plusSeconds(800)));
    }

    @Test
    void rejectsUnrelatedOrFailedTransactions() {
        String data = payment.transferData();
        assertEquals(SUCCESS, check(address, "0x", 10, 2, true, now));
        assertEquals(FAILED, check(address, "0x1234", 10, 2, true, now));
        assertEquals(MANUAL_REVIEW, check(address, "0x", 9, 2, true, now));
        assertEquals(MANUAL_REVIEW, check(address, data, 9, 2, true, now));
        assertEquals(FAILED, check(null, data, 10, 2, true, now));
        assertEquals(FAILED, check(address, data, 10, 2, false, now));
    }
}
