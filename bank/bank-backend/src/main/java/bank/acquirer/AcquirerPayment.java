package bank.acquirer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record AcquirerPayment(UUID id, UUID pspTransactionId, String merchantId, String stan, Instant pspTimestamp,
                       BigDecimal amount, String currency, Instant expiresAt, PaymentMethod method, String qrContent,
                       ExchangeRates.Quote quote, String recipientAccount) {

    boolean expiredAt(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
