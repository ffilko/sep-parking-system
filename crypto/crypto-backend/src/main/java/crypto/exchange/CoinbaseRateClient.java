package crypto.exchange;

import crypto.common.ApiException;
import crypto.config.CryptoProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Component
class CoinbaseRateClient {

    private final URI endpoint;
    private final RestClient client;

    @Autowired
    CoinbaseRateClient(CryptoProperties properties) {
        this(properties.exchange().apiUrl());
    }

    CoinbaseRateClient(URI endpoint) {
        this.endpoint = endpoint;
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).build();
    }

    Rate fetchEthRsd() {
        Response response;
        try {
            response = client.get().uri(endpoint).retrieve().body(Response.class);
        } catch (RestClientException exception) {
            throw unavailable();
        }
        Data data = response == null ? null : response.data();
        if (data == null || !"ETH".equals(data.currency()) || data.rates() == null) {
            throw unavailable();
        }
        BigDecimal rate = data.rates().get("RSD");
        if (rate == null || rate.signum() <= 0) {
            throw unavailable();
        }
        return new Rate(rate, "COINBASE", Instant.now());
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ETH/RSD exchange rate is unavailable");
    }

    record Rate(BigDecimal rsdPerEth, String source, Instant fetchedAt) {}
    private record Response(Data data) {}
    private record Data(String currency, Map<String, BigDecimal> rates) {}
}
