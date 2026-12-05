package bank.acquirer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClient;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.UUID;

/** Reports every decision to the PSP (step 6 of the card payment in the specification). */
@Component
class PspNotifier {

    private static final Logger log = LoggerFactory.getLogger(PspNotifier.class);

    private final AcquirerPaymentService service;
    private final AcquirerProperties properties;
    private final URI endpoint;
    private final RestClient client;

    @Autowired
    PspNotifier(AcquirerPaymentService service, AcquirerProperties properties,
                @Value("${bank.psp.notification-url:}") String url,
                @Value("${bank.psp.truststore:}") String truststore,
                @Value("${bank.psp.truststore-password:}") String password)
            throws GeneralSecurityException, IOException {
        this(service, properties, url, createClient(truststore, password));
    }

    PspNotifier(AcquirerPaymentService service, AcquirerProperties properties, String url, RestClient client) {
        this.service = service;
        this.properties = properties;
        this.client = client;
        endpoint = url.isBlank() ? null : URI.create(url);
        if (endpoint != null && (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getUserInfo() != null)) {
            throw new IllegalArgumentException("Configure an HTTPS PSP notification URL");
        }
    }

    // Runs only after the decision is committed, so the PSP never hears about one that was rolled back.
    @TransactionalEventListener
    void onDecision(FundsReservation.Decided decided) {
        if (endpoint != null) {
            // The buyer's page must not wait for the PSP.
            Thread.startVirtualThread(() -> report(decided.paymentId()));
        }
    }

    // shortcut: one attempt and no retry; the PSP also asks for the status, so a lost report only delays the result.
    void report(UUID paymentId) {
        try {
            var payment = service.get(paymentId);
            var body = PaymentStatusReport.of(payment, service.status(payment), properties.publicBaseUrl());
            client.post().uri(endpoint).header("X-Acquirer-Api-Key", properties.apiKey())
                    .body(body).retrieve().toBodilessEntity();
        } catch (RuntimeException exception) {
            log.warn("PSP did not receive the result of payment {} ({})", paymentId,
                    exception.getClass().getSimpleName());
        }
    }

    private static RestClient createClient(String truststore, String password)
            throws GeneralSecurityException, IOException {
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
        return RestClient.builder().requestFactory(factory).build();
    }
}
