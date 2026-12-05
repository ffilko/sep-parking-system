package bank.acquirer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Component
class ExchangeRates {

    private static final BigDecimal MAX_RSD = new BigDecimal("999999999999.99");
    private final RestClient client;
    private final Clock clock;
    private final String appId;

    @Autowired
    ExchangeRates(Clock clock, @Value("${bank.fx.app-id:}") String appId) {
        this(clock, appId, createClient());
    }

    ExchangeRates(Clock clock, String appId, RestClient client) {
        this.clock = clock;
        this.appId = appId;
        this.client = client;
    }

    Quote quote(BigDecimal amount, String currency) {
        if ("RSD".equals(currency)) {
            return new Quote(rsdAmount(amount), BigDecimal.ONE, "RSD", null);
        }
        if (appId.isBlank()) {
            throw unavailable();
        }
        LatestRates latest;
        try {
            latest = client.get().uri("/api/latest.json")
                    .header("Authorization", "Token " + appId).retrieve().body(LatestRates.class);
        } catch (RestClientException exception) {
            throw unavailable();
        }
        if (latest == null || latest.rates() == null || !"USD".equals(latest.base()) || latest.timestamp() <= 0) {
            throw unavailable();
        }
        Instant publishedAt = Instant.ofEpochSecond(latest.timestamp());
        Instant now = clock.instant();
        if (publishedAt.isAfter(now.plusSeconds(60)) || publishedAt.isBefore(now.minus(Duration.ofHours(2)))) {
            throw unavailable();
        }
        BigDecimal target = latest.rates().get("RSD");
        BigDecimal source = "USD".equals(currency) ? BigDecimal.ONE : latest.rates().get(currency);
        if (target == null || target.signum() <= 0) {
            throw unavailable();
        }
        if (source == null || source.signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Unsupported payment currency");
        }
        BigDecimal rate = target.divide(source, 18, RoundingMode.HALF_UP);
        BigDecimal converted = rsdAmount(amount.multiply(rate));
        return new Quote(converted, rate, "OPEN_EXCHANGE_RATES", publishedAt);
    }

    private static BigDecimal rsdAmount(BigDecimal amount) {
        BigDecimal rounded = amount.setScale(2, RoundingMode.HALF_UP);
        if (rounded.signum() <= 0 || rounded.compareTo(MAX_RSD) > 0) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Amount is outside the bank payment range");
        }
        return rounded;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "A current RSD exchange rate is unavailable");
    }

    private static RestClient createClient() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl("https://openexchangerates.org").requestFactory(factory).build();
    }

    record Quote(BigDecimal amountRsd, BigDecimal rate, String source, Instant publishedAt) {}
    record LatestRates(long timestamp, String base, Map<String, BigDecimal> rates) {}
}
