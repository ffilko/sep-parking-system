package psp.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public record PaymentInitRequest(
		@NotNull @DecimalMin("0.01") @Digits(integer = 15, fraction = 4) BigDecimal amount,
		@NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
		@NotBlank @Size(max = 100) String merchantOrderId,
		@NotNull Instant merchantTimestamp) {}