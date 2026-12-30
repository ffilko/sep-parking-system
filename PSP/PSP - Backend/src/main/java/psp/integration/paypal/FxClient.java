package psp.integration.paypal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import psp.common.ApiException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Component
public class FxClient {

	private static final Duration MAX_AGE = Duration.ofHours(2);

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Latest(long timestamp, String base, Map<String, BigDecimal> rates) {}

	private record Cached(Latest latest, Instant fetchedAt) {}

	private final RestClient client;
	private final String appId;
	private final Duration ttl;
	private volatile Cached cached;

	public FxClient(@Value("${psp.fx.app-id:}") String appId,
	                @Value("${psp.fx.base-url:https://openexchangerates.org}") String baseUrl,
	                @Value("${psp.fx.cache-seconds:1800}") long cacheSeconds) {
		URI base = URI.create(baseUrl);
		if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null) {
			throw new IllegalArgumentException("Configure an HTTPS exchange rate URL");
		}
		this.appId = appId;
		this.ttl = Duration.ofSeconds(cacheSeconds);
		var factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
		factory.setReadTimeout(Duration.ofSeconds(5));
		this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
	}

	public BigDecimal rate(String from, String to) {
		if (from.equals(to)) {
			return BigDecimal.ONE;
		}
		Latest latest = latest();
		BigDecimal source = "USD".equals(from) ? BigDecimal.ONE : latest.rates().get(from);
		BigDecimal target = "USD".equals(to) ? BigDecimal.ONE : latest.rates().get(to);
		if (source == null || source.signum() <= 0 || target == null || target.signum() <= 0) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
					"Exchange rate " + from + " to " + to + " is not available");
		}
		return target.divide(source, 8, RoundingMode.HALF_UP);
	}

	private Latest latest() {
		if (appId.isBlank()) {
			throw unavailable();
		}
		Instant now = Instant.now();
		Cached current = cached;
		if (current != null && now.isBefore(current.fetchedAt().plus(ttl)) && fresh(current.latest(), now)) {
			return current.latest();
		}
		try {
			Latest fetched = client.get().uri("/api/latest.json")
					.header("Authorization", "Token " + appId).retrieve().body(Latest.class);
			if (fetched == null || fetched.rates() == null || !"USD".equals(fetched.base())
					|| !fresh(fetched, now)) {
				throw unavailable();
			}
			cached = new Cached(fetched, now);
			return fetched;
		} catch (RestClientException e) {
			if (current != null && fresh(current.latest(), now)) {
				return current.latest();
			}
			throw unavailable();
		}
	}

	private static boolean fresh(Latest latest, Instant now) {
		if (latest.timestamp() <= 0 || latest.rates() == null) {
			return false;
		}
		Instant published = Instant.ofEpochSecond(latest.timestamp());
		return !published.isAfter(now.plusSeconds(60)) && !published.isBefore(now.minus(MAX_AGE));
	}

	private static ApiException unavailable() {
		return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "A current exchange rate is unavailable");
	}
}