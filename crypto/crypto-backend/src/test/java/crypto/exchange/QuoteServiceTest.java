package crypto.exchange;

import crypto.common.ApiException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class QuoteServiceTest {
    @Test
    void roundsUpOnlyAtWeiPrecisionAndRespectsBothDeadlines() {
        var now = Instant.now();
        var first = now.plusSeconds(30);
        var second = now.plusSeconds(90);
        var rate = new CoinbaseRateClient.Rate(new BigDecimal("300000"), "COINBASE", now);
        var quote = QuoteService.calculate(BigDecimal.ONE, rate, first, second);
        assertEquals(new BigInteger("3333333333334"), quote.expectedAmountWei());
        assertEquals(first, quote.expiresAt());
        assertEquals(first, QuoteService.calculate(BigDecimal.TEN, rate, second, first).expiresAt());
        assertThrows(ApiException.class, () -> QuoteService.calculate(BigDecimal.TEN, rate, now, first));
    }
}
