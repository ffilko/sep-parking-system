package crypto.outbox;

import crypto.config.CryptoProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Value;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Component
public class ResultDelivery {
    private final OutboxEventRepository events;
    private final TransactionTemplate transaction;
    private final CryptoProperties config;
    private final RestClient client;

    public ResultDelivery(OutboxEventRepository events, PlatformTransactionManager manager, CryptoProperties config,
                          @Value("${crypto.truststore:}") String truststore,
                          @Value("${crypto.truststore-password:}") String password)
            throws IOException, GeneralSecurityException {
        this.events = events;
        this.transaction = new TransactionTemplate(manager);
        this.config = config;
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

    private static byte[] signature(String key, byte[] payload) {
        try {
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    "HmacSHA256"));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Scheduled(fixedDelay = 3000)
    public void deliver() {
        String key = config.psp().sharedSecret();
        if (key == null || key.length() < 32) return;
        for (UUID id : events.dueForDelivery(Instant.now(), PageRequest.of(0, 10))) {
            String body = transaction.execute(s -> events.findDueForUpdate(id, Instant.now()).map(event -> {
                event.retry();
                return event.getPayload();
            }).orElse(null));
            if (body == null) continue;
            try {
                byte[] payload = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                String signature = java.util.HexFormat.of().formatHex(signature(key, payload));
                var response = client.post().uri(config.psp().baseUrl().resolve("/api/crypto/result"))
                        .header("X-Crypto-Signature", signature).contentType(MediaType.APPLICATION_JSON)
                        .body(payload).retrieve().toBodilessEntity();
                if (response.getStatusCode().is2xxSuccessful()) {
                    transaction.executeWithoutResult(s -> events.findById(id).orElseThrow().delivered());
                }
            } catch (RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("PSP notification {} pending ({})",
                        id, ex.getClass().getSimpleName());
            }
        }
    }
}
