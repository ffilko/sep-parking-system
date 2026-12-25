package crypto.exchange;

import com.sun.net.httpserver.HttpServer;
import crypto.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class CoinbaseRateClientTest {

    @Test
    void readsRsdPerEthWithoutLosingPrecision() throws IOException {
        var rate = fetch(200, """
                {"data":{"currency":"ETH","rates":{"USD":"1500","RSD":"172329.589866583338604355"}}}
                """);
        assertEquals(new BigDecimal("172329.589866583338604355"), rate.rsdPerEth());
        assertEquals("COINBASE", rate.source());
        assertNotNull(rate.fetchedAt());
    }

    @Test
    void rejectsInvalidRatesAndProviderErrors() {
        assertUnavailable(200, """
                {"data":{"currency":"USD","rates":{"RSD":"100"}}}
                """);
        for (String rates : new String[]{"{}", "{\"RSD\":\"0\"}", "{\"RSD\":\"-1\"}", "{\"RSD\":\"abc\"}"}) {
            assertUnavailable(200, "{\"data\":{\"currency\":\"ETH\",\"rates\":" + rates + "}}");
        }
        assertUnavailable(429, "{}");
    }

    private void assertUnavailable(int status, String body) {
        var error = assertThrows(ApiException.class, () -> fetch(status, body));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
    }

    private CoinbaseRateClient.Rate fetch(int status, String body) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/exchange-rates", exchange -> {
            try (exchange) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort()
                    + "/v2/exchange-rates?currency=ETH");
            return new CoinbaseRateClient(endpoint).fetchEthRsd();
        } finally {
            server.stop(0);
        }
    }
}
