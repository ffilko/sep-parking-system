package bank.acquirer;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record CreatePaymentRequest(@NotNull UUID pspTransactionId,
                            @NotBlank @Size(max = 100) String merchantId,
                            @NotBlank @Pattern(regexp = "[0-9]{6}") String stan,
                            @NotNull Instant pspTimestamp,
                            @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal amount,
                            @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
                            @NotNull Instant expiresAt,
                            @NotBlank String method,
                            String recipientAccount) {}
