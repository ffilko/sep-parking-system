
package rs.ac.uns.ftn.sep.parking.psp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Component
public class PspClient {

	private static final Logger log = LoggerFactory.getLogger(PspClient.class);

	public record InitRequest(BigDecimal amount, String currency, String merchantOrderId,
	                          Instant merchantTimestamp) {}

	public record InitResponse(UUID transactionId, String paymentUrl, Instant expiresAt) {}

	private record RefundRequest(String merchantOrderId) {}

	private record RefundResponse(UUID transactionId, Instant refundedAt) {}

	private final RestClient client;
	private final String merchantId;
	private final String apiKey;

	public PspClient(@Value("${parking.psp.base-url}") String baseUrl,
	                 @Value("${parking.psp.merchant-id}") String merchantId,
	                 @Value("${parking.psp.api-key}") String apiKey,
	                 @Value("${parking.psp.truststore}") String truststorePath,
	                 @Value("${parking.psp.truststore-password}") String truststorePassword) throws Exception {
		this.merchantId = merchantId;
		this.apiKey = apiKey;

		KeyStore trustStore = KeyStore.getInstance("PKCS12");
		try (InputStream in = Files.newInputStream(Path.of(truststorePath))) {
			trustStore.load(in, truststorePassword.toCharArray());
		}
		TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		tmf.init(trustStore);
		SSLContext ssl = SSLContext.getInstance("TLS");
		ssl.init(null, tmf.getTrustManagers(), null);

		HttpClient http = HttpClient.newBuilder()
				.sslContext(ssl)
				.connectTimeout(Duration.ofSeconds(3))
				.build();
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
		factory.setReadTimeout(Duration.ofSeconds(5));

		this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	/** Safe to repeat: the PSP refunds one transaction once and answers with the same time. */
	public Instant refund(String merchantOrderId) {
		RefundResponse response = client.post()
				.uri("/api/payments/refund")
				.header("X-Merchant-Id", merchantId)
				.header("X-Api-Key", apiKey)
				.contentType(MediaType.APPLICATION_JSON)
				.body(new RefundRequest(merchantOrderId))
				.retrieve()
				.body(RefundResponse.class);
		if (response == null || response.refundedAt() == null) {
			throw new IllegalStateException("PSP did not confirm the refund");
		}
		return response.refundedAt();
	}

	public InitResponse initTransaction(String merchantOrderId, BigDecimal amount, String currency) {
		String isoCurrency = currency == null ? null : currency.trim().toUpperCase(Locale.ROOT);
		log.info("PSP init -> order={}, amount={}, currency=[{}]", merchantOrderId, amount, isoCurrency);
		try {
			return client.post()
					.uri("/api/payments/init")
					.header("X-Merchant-Id", merchantId)
					.header("X-Api-Key", apiKey)
					.contentType(MediaType.APPLICATION_JSON)
					.body(new InitRequest(amount, isoCurrency, merchantOrderId, Instant.now()))
					.retrieve()
					.body(InitResponse.class);
		} catch (RestClientResponseException e) {
			// PSP je odgovorio greškom: u logu ostaje status i telo (npr. koje polje je neispravno)
			log.warn("PSP init rejected order {}: {} {}", merchantOrderId, e.getStatusCode(), e.getResponseBodyAsString());
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Payment service rejected the request");
		} catch (RestClientException e) {
			// mrežna ili SSL greška
			log.warn("PSP initialization failed for order {}", merchantOrderId, e);
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Payment service is currently unavailable");
		}
	}
}
