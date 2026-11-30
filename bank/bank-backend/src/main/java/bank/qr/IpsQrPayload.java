package bank.qr;

import java.math.BigDecimal;

public record IpsQrPayload(String account, String recipient, BigDecimal amountRsd,
                           String paymentCode, String merchantCategory,
                           String transactionReference, String purpose) {}
