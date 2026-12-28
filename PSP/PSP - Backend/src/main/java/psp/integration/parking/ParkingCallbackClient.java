package psp.integration.parking;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Component
public class ParkingCallbackClient {

    private final URI endpoint;
    private final RestClient client;

    public ParkingCallbackClient(@Value("${psp.parking.callback-url:}") String url,
                                 @Value("${psp.parking.truststore:}") String truststore,
                                 @Value("${psp.parking.truststore-password:}") String password)
            throws IOException, GeneralSecurityException {
        endpoint = url.isBlank() ? null : URI.create(url);
        if (endpoint != null && (!"https".equalsIgnoreCase(endpoint.getScheme())
                || endpoint.getHost() == null || endpoint.getUserInfo() != null || endpoint.getFragment() != null)) {
            throw new IllegalArgumentException("Configure a valid HTTPS parking callback URL");
        }
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3));
        if (!truststore.isBlank()) {
            var store = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(Path.of(truststore))) {
                store.load(input, password.toCharArray());
            }
            var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            trust.init(store);
            var ssl = SSLContext.getInstance("TLS");
            ssl.init(null, trust.getTrustManagers(), null);
            http.sslContext(ssl);
        }
        var factory = new JdkClientHttpRequestFactory(http.build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).build();
    }

    public boolean configured() {
        return endpoint != null;
    }

    public boolean accepts(String merchantUrl) {
        return configured() && endpoint.toString().equals(merchantUrl);
    }

    public void deliver(String secret, Result result) {
        var response = client.post().uri(endpoint).header("X-PSP-Callback-Key", secret)
                .body(result).retrieve().toBodilessEntity();
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new IllegalStateException("Unexpected parking callback response");
        }
    }

    public record Result(Long orderId, UUID pspTransactionId, String status, BigDecimal paidAmount,
                         String currency, UUID merchantOrderReference, Instant decidedAt) {}
}
