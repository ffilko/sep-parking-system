package crypto.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties("crypto")
public record CryptoProperties(
        URI frontendUrl,
        String merchantWallet,
        Ethereum ethereum,
        Exchange exchange,
        Psp psp,
        Duration quoteTtl
) {
    public record Ethereum(URI rpcUrl, long chainId, int minConfirmations, Duration pollInterval) {
        @Override
        public String toString() {
            return "Ethereum[chainId=" + chainId + ", rpcUrl=REDACTED]";
        }
    }

    public record Exchange(URI apiUrl, Duration maxRateAge) {}

    public record Psp(URI baseUrl, String sharedSecret) {
        @Override
        public String toString() {
            return "Psp[baseUrl=" + baseUrl + ", sharedSecret=REDACTED]";
        }
    }
}
