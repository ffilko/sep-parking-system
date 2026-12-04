package psp.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentPageResponse(UUID transactionId, String merchantName, BigDecimal amount,
                                  String currency, Instant expiresAt, List<Method> methods, Method startedMethod) {
	public record Method(String code, String name) {}
}
