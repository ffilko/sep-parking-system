package bank.acquirer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;

@Validated
@ConfigurationProperties("bank.acquirer")
public record AcquirerProperties(@NotBlank String apiKey, @NotBlank String merchantId,
                                 @Pattern(regexp = "[A-Za-z0-9]{8}") @NotBlank String terminalId,
                                 @Pattern(regexp = "[0-9]{18}") @NotBlank String account,
                                 @NotBlank String recipient,
                                 @Pattern(regexp = "[0-9]{3}") @NotBlank String paymentCode,
                                 @Pattern(regexp = "[0-9]{4}") @NotBlank String merchantCategory,
                                 @jakarta.validation.constraints.NotNull URI publicBaseUrl) {}
