package bank.acquirer;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class ExchangeRatesTest {

    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void convertsEurAndUsdFromTheSameUsdRateTable() {
        var rates = ratesAt(NOW.minusSeconds(600), HttpStatus.OK);
        var eur = rates.quote(new BigDecimal("10.00"), "EUR");
        var usd = rates.quote(new BigDecimal("10.00"), "USD");

        assertEquals(new BigDecimal("1172.35"), eur.amountRsd());
        assertEquals(new BigDecimal("1055.12"), usd.amountRsd());
        assertEquals(NOW.minusSeconds(600), eur.publishedAt());
        assertEquals("OPEN_EXCHANGE_RATES", eur.source());
    }

    @Test
    void usesDinarsWithoutRequestingAnExternalRate() {
        var rates = new ExchangeRates(CLOCK, "", null);
        var quote = rates.quote(new BigDecimal("120.00"), "RSD");
        assertEquals(new BigDecimal("120.00"), quote.amountRsd());
        assertEquals(BigDecimal.ONE, quote.rate());
        assertNull(quote.publishedAt());
    }

    @Test
    void rejectsStaleRatesAndProviderFailures() {
        for (var rates : new ExchangeRates[] {
                ratesAt(NOW.minusSeconds(7201), HttpStatus.OK),
                ratesAt(NOW, HttpStatus.SERVICE_UNAVAILABLE)
        }) {
            var error = assertThrows(ResponseStatusException.class,
                    () -> rates.quote(BigDecimal.TEN, "EUR"));
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatusCode());
        }
    }

    @Test
    void rejectsAnUnsupportedCurrency() {
        var error = assertThrows(ResponseStatusException.class,
                () -> ratesAt(NOW, HttpStatus.OK).quote(BigDecimal.TEN, "GBP"));
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, error.getStatusCode());
    }

    private ExchangeRates ratesAt(Instant publishedAt, HttpStatus status) {
        String body = """
                {"base":"USD","timestamp":%d,"rates":{"EUR":0.9,"RSD":105.5115}}
                """.formatted(publishedAt.getEpochSecond());
        var client = RestClient.builder().baseUrl("https://example.test").requestFactory((uri, method) -> {
            var request = new MockClientHttpRequest(method, uri);
            var response = new MockClientHttpResponse(body.getBytes(StandardCharsets.UTF_8), status);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            request.setResponse(response);
            return request;
        }).build();
        return new ExchangeRates(CLOCK, "test-app-id", client);
    }
}
