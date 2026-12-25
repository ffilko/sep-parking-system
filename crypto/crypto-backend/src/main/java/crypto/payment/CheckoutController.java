package crypto.payment;

import crypto.common.ApiException;
import crypto.config.CryptoProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class CheckoutController {
    private final CheckoutService service;
    private final CryptoProperties config;

    public CheckoutController(CheckoutService service, CryptoProperties config) {
        this.service = service;
        this.config = config;
    }

    public record Start(@NotNull UUID transactionId, @NotBlank String merchantId,
                        @NotNull @Positive @Digits(integer = 15, fraction = 4) BigDecimal amount,
                        @NotNull @Pattern(regexp = "RSD") String currency, @NotNull Instant expiresAt) {}
    public record Redirect(UUID reference, String token, Instant expiresAt, String recipient, String wei, int required) {}
    public record Proof(UUID transactionId, UUID reference, CryptoPaymentStatus status, String hash,
                        String recipient, String wei, int confirmations, long chainId, Instant minedAt) {}
    public record Submission(@NotNull @Pattern(regexp = "0x[0-9A-Fa-f]{64}") String hash) {}
    public record View(String amount, String price, String wei, String recipient, long chainId, String data,
                       Instant expiresAt, CryptoPaymentStatus status, String hash, int confirmations,
                       int required, String returnUrl) {}

    @PostMapping("/internal/payments")
    public Redirect start(@RequestHeader("X-Crypto-Key") String key, @Valid @RequestBody Start request) {
        authenticate(key);
        if (config.ethereum().rpcUrl() == null || config.ethereum().rpcUrl().toString().isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Sepolia is unavailable");
        }
        return service.start(request);
    }

    @GetMapping("/internal/payments/{reference}")
    public Proof proof(@RequestHeader("X-Crypto-Key") String key, @PathVariable UUID reference) {
        authenticate(key);
        return service.proof(reference);
    }

    private void authenticate(String key) {
        String secret = config.psp().sharedSecret();
        if (secret == null || secret.isBlank() || secret.length() < 32 || !MessageDigest.isEqual(
                secret.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid PSP credentials");
        }
    }

    @GetMapping("/checkout/{token}")
    public View details(@PathVariable String token) {
        return service.checkout(token, null, false);
    }

    @PostMapping("/checkout/{token}/submit")
    public View submit(@PathVariable String token, @Valid @RequestBody Submission submission) {
        return service.checkout(token, submission.hash(), false);
    }

    @PostMapping("/checkout/{token}/cancel")
    public View cancel(@PathVariable String token) {
        return service.checkout(token, null, true);
    }
}
