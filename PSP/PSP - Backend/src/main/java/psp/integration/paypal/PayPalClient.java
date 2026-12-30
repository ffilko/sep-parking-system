package psp.integration.paypal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import psp.common.ApiException;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@Component
public class PayPalClient {

	private static final Logger log = LoggerFactory.getLogger(PayPalClient.class);

	public record Credentials(String clientId, String secret) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Money(@JsonProperty("currency_code") String currencyCode, String value) {
		public BigDecimal decimal() {
			try {
				return value == null ? null : new BigDecimal(value);
			} catch (NumberFormatException e) {
				return null;
			}
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Link(String href, String rel) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Capture(String id, String status, Money amount) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Payments(List<Capture> captures) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record PurchaseUnit(@JsonProperty("custom_id") String customId, Money amount, Payments payments) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	public record Order(String id, String status, List<Link> links,
	                    @JsonProperty("purchase_units") List<PurchaseUnit> purchaseUnits) {

		public String approveUrl() {
			if (links == null) return null;
			return links.stream()
					.filter(l -> "payer-action".equals(l.rel()) || "approve".equals(l.rel()))
					.map(Link::href).findFirst().orElse(null);
		}

		public PurchaseUnit unit() {
			return purchaseUnits == null || purchaseUnits.isEmpty() ? null : purchaseUnits.get(0);
		}

		public Capture firstCapture() {
			PurchaseUnit unit = unit();
			if (unit == null || unit.payments() == null || unit.payments().captures() == null
					|| unit.payments().captures().isEmpty()) {
				return null;
			}
			return unit.payments().captures().get(0);
		}
	}

	public static class DeclinedException extends RuntimeException {
		public DeclinedException() { super("PayPal declined the payment"); }
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record TokenResponse(@JsonProperty("access_token") String accessToken,
	                     @JsonProperty("expires_in") Long expiresIn) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record ErrorDetail(String issue) {}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record ErrorBody(String name, List<ErrorDetail> details) {}

	private record CachedToken(String value, Instant expiresAt) {}

	private final RestClient client;
	private final Map<String, CachedToken> tokens = new ConcurrentHashMap<>();

	public PayPalClient(@Value("${psp.paypal.base-url:https://api-m.sandbox.paypal.com}") String baseUrl) {
		URI base = URI.create(baseUrl);
		if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null) {
			throw new IllegalArgumentException("Configure an HTTPS PayPal base URL");
		}
		var factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
		factory.setReadTimeout(Duration.ofSeconds(10));
		this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	public void verify(Credentials credentials) {
		token(credentials, true);
	}

	public Order createOrder(Credentials credentials, UUID transactionId, BigDecimal amount, String currency,
	                         URI returnUrl, URI cancelUrl) {
		Map<String, Object> body = Map.of(
				"intent", "CAPTURE",
				"purchase_units", List.of(Map.of(
						"custom_id", transactionId.toString(),
						"amount", Map.of("currency_code", currency, "value", amount.toPlainString()))),
				"payment_source", Map.of("paypal", Map.of("experience_context", Map.of(
						"return_url", returnUrl.toString(),
						"cancel_url", cancelUrl.toString(),
						"user_action", "PAY_NOW",
						"shipping_preference", "NO_SHIPPING"))));
		return call(() -> client.post().uri("/v2/checkout/orders")
				.headers(h -> h.setBearerAuth(token(credentials, false)))
				.header("PayPal-Request-Id", "order-" + transactionId)
				.header("Prefer", "return=representation")
				.contentType(MediaType.APPLICATION_JSON)
				.body(body)
				.retrieve().body(Order.class));
	}

	public Order getOrder(Credentials credentials, String orderId) {
		return call(() -> client.get().uri("/v2/checkout/orders/{id}", orderId)
				.headers(h -> h.setBearerAuth(token(credentials, false)))
				.retrieve().body(Order.class));
	}

	public Order capture(Credentials credentials, String orderId, UUID transactionId) {
		try {
			Order order = client.post().uri("/v2/checkout/orders/{id}/capture", orderId)
					.headers(h -> h.setBearerAuth(token(credentials, false)))
					.header("PayPal-Request-Id", "capture-" + transactionId)
					.header("Prefer", "return=representation")
					.contentType(MediaType.APPLICATION_JSON)
					.body(Map.of())
					.retrieve().body(Order.class);
			if (order == null) {
				throw unavailable();
			}
			return order;
		} catch (RestClientResponseException e) {
			if (e.getStatusCode().value() == 422) {
				String issue = firstIssue(e);
				if ("ORDER_ALREADY_CAPTURED".equals(issue)) {
					return getOrder(credentials, orderId);
				}
				if ("INSTRUMENT_DECLINED".equals(issue)) {
					throw new DeclinedException();
				}
				if ("ORDER_NOT_APPROVED".equals(issue)) {
					throw new ApiException(HttpStatus.CONFLICT, "The buyer has not approved the PayPal order yet");
				}
			}
			throw map(e);
		} catch (RestClientException e) {
			throw unavailable();
		}
	}

	private String token(Credentials credentials, boolean fresh) {
		String key = credentials.clientId() + "|" + digest(credentials.secret());
		CachedToken cached = fresh ? null : tokens.get(key);
		if (cached != null && cached.expiresAt().isAfter(Instant.now().plusSeconds(60))) {
			return cached.value();
		}
		try {
			var form = new LinkedMultiValueMap<String, String>();
			form.add("grant_type", "client_credentials");
			TokenResponse response = client.post().uri("/v1/oauth2/token")
					.headers(h -> h.setBasicAuth(credentials.clientId(), credentials.secret()))
					.contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.body(form)
					.retrieve().body(TokenResponse.class);
			if (response == null || response.accessToken() == null) {
				throw unavailable();
			}
			long seconds = response.expiresIn() == null ? 300 : response.expiresIn();
			tokens.put(key, new CachedToken(response.accessToken(), Instant.now().plusSeconds(seconds)));
			return response.accessToken();
		} catch (RestClientResponseException e) {
			int status = e.getStatusCode().value();
			if (status == 400 || status == 401) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "PayPal rejected these credentials");
			}
			throw unavailable();
		} catch (RestClientException e) {
			throw unavailable();
		}
	}

	private <T> T call(Supplier<T> action) {
		try {
			T result = action.get();
			if (result == null) {
				throw unavailable();
			}
			return result;
		} catch (RestClientResponseException e) {
			throw map(e);
		} catch (RestClientException e) {
			throw unavailable();
		}
	}

	private ApiException map(RestClientResponseException e) {
		int status = e.getStatusCode().value();
		log.warn("PayPal call failed: {} {}", status, e.getResponseBodyAsString());
		if (status == 401) {
			tokens.clear();
			return unavailable();
		}
		if (status == 422) {
			return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "PayPal cannot process this payment");
		}
		if (status == 429 || status >= 500) {
			return unavailable();
		}
		return new ApiException(HttpStatus.BAD_GATEWAY, "PayPal rejected the request");
	}

	private static String firstIssue(RestClientResponseException e) {
		try {
			ErrorBody body = e.getResponseBodyAs(ErrorBody.class);
			if (body != null && body.details() != null && !body.details().isEmpty()) {
				return body.details().get(0).issue();
			}
		} catch (RuntimeException ignored) {}
		return null;
	}

	private static ApiException unavailable() {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PayPal is temporarily unavailable");
	}

	private static String digest(String secret) {
		try {
			return HexFormat.of().formatHex(
					MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}