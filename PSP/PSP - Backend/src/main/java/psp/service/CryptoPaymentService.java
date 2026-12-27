package psp.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import psp.common.ApiException;
import psp.model.ClientPaymentMethod;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.TransactionRepository;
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
import java.math.BigDecimal;
import java.net.URI;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import tools.jackson.databind.ObjectMapper;

@Service
public class CryptoPaymentService {
    private final TransactionRepository transactions;
    private final ClientPaymentMethodRepository methods;
    private final AuditService audit;
    private final RestClient client;
    private final URI endpoint;
    private final URI frontend;
    private final String key;
    private final String parkingId;
    private final ObjectMapper json;

    public CryptoPaymentService(TransactionRepository transactions, ClientPaymentMethodRepository methods,
                                AuditService audit, ObjectMapper json,
                                @Value("${psp.crypto.url:https://localhost:8446}") URI base,
                                @Value("${psp.crypto.frontend:https://localhost:5176}") URI frontend,
                                @Value("${CRYPTO_PSP_SHARED_SECRET:}") String key,
                                @Value("${psp.crypto.merchant-id:${psp.acquirer.psp-merchant-id:}}") String parkingId,
                                @Value("${psp.crypto.truststore:}") String truststore,
                                @Value("${psp.crypto.truststore-password:}") String password)
            throws GeneralSecurityException, IOException {
        this.transactions = transactions;
        this.methods = methods;
        this.audit = audit;
        this.json = json;
        this.frontend = frontend;
        this.key = key;
        this.parkingId = parkingId;
        for (URI uri : new URI[]{base, frontend}) {
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IllegalArgumentException("Configure HTTPS crypto URLs");
            }
        }
        endpoint = base.resolve("/api/internal/payments");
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
        factory.setReadTimeout(Duration.ofSeconds(12));
        client = RestClient.builder().requestFactory(factory).build();
    }

    record Request(UUID transactionId, String merchantId, BigDecimal amount, String currency, Instant expiresAt) {}
    record Response(UUID reference, String token, Instant expiresAt, String recipient, String wei, int required) {}
    record Proof(UUID transactionId, UUID reference, String status, String hash, String recipient, String wei,
                 int confirmations, long chainId, Instant minedAt) {}
    public record Result(UUID transactionId, UUID reference, BigDecimal amount, String currency,
                         String status, String hash) {}

    private Transaction lock(UUID id) {
        var tx = transactions.findForPaymentStart(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Payment not found"));
        if (parkingId.isBlank() || !parkingId.equals(tx.getClient().getMerchantId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Unknown crypto merchant");
        }
        return tx;
    }

    @Transactional
    public BankPaymentStartService.CheckoutRedirect start(UUID id) {
        if (key.isBlank() || key.length() < 32) throw unavailable();
        var tx = lock(id);
        if (!tx.getExpiresAt().isAfter(Instant.now())) throw new ApiException(HttpStatus.GONE, "Payment expired");
        if (!tx.getClient().isActive() || !"RSD".equals(tx.getCurrency())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Crypto checkout requires an active merchant and RSD");
        }
        if (tx.getStatus() != TransactionStatus.CREATED &&
                !(tx.getStatus() == TransactionStatus.IN_PROGRESS && tx.getCryptoReference() != null)) {
            throw new ApiException(HttpStatus.CONFLICT, "Payment already started");
        }
        var method = methods.findByClientId(tx.getClient().getId()).stream()
                .filter(ClientPaymentMethod::isActive).map(ClientPaymentMethod::getPaymentMethod)
                .filter(m -> m.isActive() && "CRYPTO".equals(m.getCode())).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "Crypto is not enabled"));
        var request = new Request(id, "PARKING_SERVICE", tx.getAmount(), tx.getCurrency(), tx.getExpiresAt());
        Response result;
        try {
            result = client.post().uri(endpoint).header("X-Crypto-Key", key).body(request)
                    .retrieve().body(Response.class);
        } catch (RestClientException ex) {
            throw unavailable();
        }
        if (result == null || result.token() == null || !result.token().matches("[a-f0-9]{64}")
                || result.recipient() == null || !result.recipient().matches("0x[a-fA-F0-9]{40}")
                || result.wei() == null || !result.wei().matches("[1-9][0-9]{0,77}") || result.required() < 1
                || result.reference() == null || result.expiresAt() == null || result.expiresAt().isAfter(tx.getExpiresAt())
                || (tx.getCryptoReference() != null && !tx.getCryptoReference().equals(result.reference()))) {
            throw unavailable();
        }
        if (tx.getCryptoReference() == null) {
            tx.recordQuote(result.recipient(), result.wei(), result.required(), result.expiresAt());
        }
        tx.setPaymentMethod(method);
        tx.setCryptoReference(result.reference());
        tx.setStatus(TransactionStatus.IN_PROGRESS);
        return new BankPaymentStartService.CheckoutRedirect(frontend.resolve("/pay/" + result.token()), result.expiresAt());
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Crypto checkout unavailable");
    }

    static byte[] signature(String key, byte[] payload) {
        try {
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    "HmacSHA256"));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    Proof proof(UUID reference) {
        try {
            return client.get().uri(endpoint + "/" + reference).header("X-Crypto-Key", key)
                    .retrieve().body(Proof.class);
        } catch (RestClientException ex) {
            throw unavailable();
        }
    }

    @Transactional
    public void complete(String provided, byte[] payload) {
        if (key.isBlank() || key.length() < 32 || !provided.matches("[0-9a-f]{64}")
                || !MessageDigest.isEqual(signature(key, payload), java.util.HexFormat.of().parseHex(provided))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid crypto credentials");
        }
        Result result = json.readValue(payload, Result.class);
        if (result.transactionId() == null || result.status() == null || result.amount() == null) throw conflict();
        var tx = lock(result.transactionId());
        if (tx.getCryptoReference() == null || !tx.getCryptoReference().equals(result.reference())
                || !"CRYPTO".equals(tx.getPaymentMethod().getCode())
                || !tx.getCurrency().equals(result.currency()) || tx.getAmount().compareTo(result.amount()) != 0
                || (result.hash() != null && !result.hash().matches("0x[a-f0-9]{64}"))) throw conflict();
        TransactionStatus status = switch (result.status()) {
            case "SUCCESS" -> {
                if (result.hash() == null) throw conflict();
                yield TransactionStatus.SUCCESS;
            }
            case "FAILED", "CANCELLED" -> TransactionStatus.FAILED;
            case "EXPIRED" -> TransactionStatus.EXPIRED;
            case "MANUAL_REVIEW" -> TransactionStatus.ERROR;
            default -> throw conflict();
        };
        if (tx.getStatus() == status && Objects.equals(tx.getCryptoHash(), result.hash())) return;
        if (tx.getStatus() != TransactionStatus.IN_PROGRESS) throw conflict();
        if (status == TransactionStatus.SUCCESS) {
            Proof proof = proof(result.reference());
            if (proof == null || !"SUCCESS".equals(proof.status()) || !tx.getId().equals(proof.transactionId())
                    || !tx.getCryptoReference().equals(proof.reference()) || !result.hash().equals(proof.hash())
                    || proof.chainId() != 11155111 || !tx.getCryptoRecipient().equalsIgnoreCase(proof.recipient())
                    || !tx.getCryptoWei().equals(proof.wei()) || proof.confirmations() < tx.getCryptoRequired()
                    || proof.minedAt() == null || !proof.minedAt().isBefore(tx.getCryptoExpiresAt())) throw conflict();
            tx.setCryptoMinedAt(proof.minedAt());
        }
        tx.setCryptoHash(result.hash());
        tx.setStatus(status);
        tx.scheduleCallback(Instant.now());
        audit.logPaymentFinalized(tx);
    }

    private ApiException conflict() {
        return new ApiException(HttpStatus.CONFLICT, "Unexpected crypto payment result");
    }
}
