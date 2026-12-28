package psp.integration.acquirer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import psp.common.ApiException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.io.IOException;

@Component
public class AcquirerClient {

    private final String apiKey;
    private final String merchantId;
    private final String pspMerchantId;
    private final RestClient client;

    public AcquirerClient(@Value("${psp.acquirer.base-url:}") String baseUrl,
                          @Value("${psp.acquirer.api-key:}") String apiKey,
                          @Value("${psp.acquirer.merchant-id:}") String merchantId,
                          @Value("${psp.acquirer.psp-merchant-id:}") String pspMerchantId,
                          @Value("${psp.acquirer.truststore:}") String truststore,
                          @Value("${psp.acquirer.truststore-password:}") String password)
            throws GeneralSecurityException, IOException {
        this.apiKey = apiKey;
        this.merchantId = merchantId;
        this.pspMerchantId = pspMerchantId;
        if (baseUrl.isBlank()) {
            client = null;
            return;
        }
        if (!"https".equalsIgnoreCase(URI.create(baseUrl).getScheme()) || apiKey.isBlank()
                || merchantId.isBlank() || pspMerchantId.isBlank()) {
            throw new IllegalArgumentException("Configure an HTTPS bank URL, API key and both merchant IDs");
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
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    // Only the bank and the PSP know this key, so it also proves that a report came from the bank.
    public boolean isBankKey(String key) {
        return client != null && key != null
                && MessageDigest.isEqual(apiKey.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8));
    }

    public String merchantIdFor(String clientMerchantId) {
        if (client == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Bank is not configured");
        }
        if (!pspMerchantId.equals(clientMerchantId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Merchant has no bank account configured");
        }
        return merchantId;
    }

    public PaymentResponse create(PaymentRequest request) {
        var response = recover(request);
        if (response == null || "EXPIRED".equals(response.status())) {
            throw new ApiException(HttpStatus.GONE, "Bank payment has expired");
        }
        if (!"PENDING".equals(response.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "Bank already processed the payment");
        }
        return response;
    }

    public PaymentResponse recover(PaymentRequest request) {
        try {
            var response = client.post().uri("/api/acquirer/payments")
                    .header("X-Acquirer-Api-Key", apiKey).body(request)
                    .retrieve().body(PaymentResponse.class);
            if (response == null || response.paymentId() == null || response.paymentUrl() == null
                    || !"https".equalsIgnoreCase(response.paymentUrl().getScheme())
                    || response.paymentUrl().getHost() == null || response.paymentUrl().getUserInfo() != null
                    || !request.expiresAt().equals(response.expiresAt())
                    || !request.pspTransactionId().equals(response.pspTransactionId())
                    || !request.stan().equals(response.stan())
                    || response.originalAmount() == null || response.originalAmount().compareTo(request.amount()) != 0
                    || !request.currency().equals(response.originalCurrency())
                    || response.amountRsd() == null || response.amountRsd().signum() <= 0
                    || ("RSD".equals(request.currency()) && response.amountRsd().compareTo(request.amount()) != 0)) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Invalid bank payment response");
            }
            return response;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 410) {
                return null;
            }
            if (exception.getStatusCode().value() == 422) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Bank cannot process this currency or method");
            }
            if (exception.getStatusCode().value() == 503) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Bank or exchange rate is temporarily unavailable");
            }
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Bank rejected the payment request");
        } catch (RestClientException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Could not confirm bank request. Try again.");
        }
    }

    public boolean configured() {
        return client != null;
    }

    public PaymentResponse status(UUID paymentId) {
        return client.get().uri("/api/acquirer/payments/{id}", paymentId)
                .header("X-Acquirer-Api-Key", apiKey).retrieve().body(PaymentResponse.class);
    }

    /** Safe to repeat: the bank returns the money once and answers with the same time. */
    public Instant refund(UUID paymentId) {
        if (client == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Bank is not configured");
        }
        RefundResponse response;
        try {
            response = client.post().uri("/api/acquirer/payments/{id}/refund", paymentId)
                    .header("X-Acquirer-Api-Key", apiKey).retrieve().body(RefundResponse.class);
        } catch (RestClientResponseException exception) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Bank rejected the refund");
        } catch (RestClientException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Could not confirm the refund. Try again.");
        }
        if (response == null || !paymentId.equals(response.paymentId()) || response.refundedAt() == null) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Invalid bank refund response");
        }
        return response.refundedAt();
    }

    private record RefundResponse(UUID paymentId, Instant refundedAt) {}

    public record PaymentRequest(UUID pspTransactionId, String merchantId, String stan, Instant pspTimestamp,
                                 BigDecimal amount, String currency, Instant expiresAt, String method, String recipientAccount) {}

    public record PaymentResponse(UUID paymentId, URI paymentUrl, Instant expiresAt, String status,
                                  BigDecimal amountRsd, BigDecimal originalAmount, String originalCurrency,
                                  UUID pspTransactionId, String stan,
                                  UUID globalTransactionId, Instant acquirerTimestamp) {}
}
