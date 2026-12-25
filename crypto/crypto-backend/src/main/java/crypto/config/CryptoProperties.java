package crypto.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.time.Duration;

@Validated
@ConfigurationProperties("crypto")
public record CryptoProperties(
        URI frontendUrl,
        @Pattern(regexp = "^$|^0x(?!0{40}$)[a-fA-F0-9]{40}$",
                message = "Use a non-zero Ethereum address starting with 0x") String merchantWallet,
        @Valid @NotNull Ethereum ethereum,
        @Valid @NotNull Exchange exchange,
        @Valid @NotNull Psp psp,
        @NotNull Duration quoteTtl
) {
    @AssertTrue(message = "Crypto frontend URL must be an absolute HTTP or HTTPS URL")
    public boolean isFrontendUrlValid() {
        return validUrl(frontendUrl, true);
    }

    @AssertTrue(message = "Quote lifetime must be positive")
    public boolean isQuoteTtlValid() {
        return quoteTtl != null && quoteTtl.isPositive();
    }

    private static boolean validUrl(URI uri, boolean allowHttp) {
        return uri != null && uri.getHost() != null && uri.getUserInfo() == null
                && uri.getFragment() == null && uri.getPort() != 0 && uri.getPort() <= 65535
                && ("https".equalsIgnoreCase(uri.getScheme())
                    || (allowHttp && "http".equalsIgnoreCase(uri.getScheme())));
    }

    public record Ethereum(URI rpcUrl, long chainId, @Positive int minConfirmations, Duration pollInterval) {
        @AssertTrue(message = "Only Ethereum Sepolia (11155111) is supported")
        public boolean isSepolia() {
            return chainId == 11155111L;
        }

        @AssertTrue(message = "RPC URL must use HTTPS when configured")
        public boolean isRpcUrlValid() {
            return rpcUrl == null || rpcUrl.toString().isEmpty() || validUrl(rpcUrl, false);
        }

        @AssertTrue(message = "Polling interval must be at least one millisecond")
        public boolean isPollIntervalValid() {
            return pollInterval != null && pollInterval.compareTo(Duration.ofMillis(1)) >= 0;
        }

        @Override
        public String toString() {
            return "Ethereum[chainId=" + chainId + ", rpcUrl=REDACTED]";
        }
    }

    public record Exchange(URI apiUrl, Duration maxRateAge) {
        @AssertTrue(message = "Exchange API URL must use HTTPS")
        public boolean isApiUrlValid() {
            return validUrl(apiUrl, false);
        }

        @AssertTrue(message = "Maximum rate age must be positive")
        public boolean isMaxRateAgeValid() {
            return maxRateAge != null && maxRateAge.isPositive();
        }
    }

    public record Psp(URI baseUrl, String sharedSecret) {
        @AssertTrue(message = "PSP URL must use HTTPS")
        public boolean isBaseUrlValid() {
            return validUrl(baseUrl, false);
        }

        @Override
        public String toString() {
            return "Psp[baseUrl=" + baseUrl + ", sharedSecret=REDACTED]";
        }
    }
}
