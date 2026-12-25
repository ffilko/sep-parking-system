package crypto.exchange;

import crypto.common.ApiException;
import crypto.config.CryptoProperties;
import crypto.payment.CryptoPayment.Quote;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;

@Service
public class QuoteService {
    private final CoinbaseRateClient client;
    private final CryptoProperties properties;
    private CoinbaseRateClient.Rate latest;

    public QuoteService(CoinbaseRateClient client, CryptoProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    private synchronized CoinbaseRateClient.Rate current() {
        if (latest == null || !Instant.now().isBefore(latest.fetchedAt().plus(properties.exchange().maxRateAge()))) {
            latest = client.fetchEthRsd();
        }
        return latest;
    }

    public Quote quote(BigDecimal amount, Instant deadline) {
        var rate = current();
        return calculate(amount, rate, deadline, Instant.now().plus(properties.quoteTtl()));
    }

    static Quote calculate(BigDecimal amount, CoinbaseRateClient.Rate rate, Instant deadline, Instant validUntil) {
        Instant expires = deadline.isBefore(validUntil) ? deadline : validUntil;
        if (!expires.isAfter(Instant.now().plusSeconds(1))) {
            throw new ApiException(HttpStatus.GONE, "Checkout expired");
        }
        BigDecimal price = rate.rsdPerEth().setScale(18, RoundingMode.HALF_UP);
        if (price.signum() <= 0 || price.precision() > 38) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Invalid ETH price");
        }
        var wei = amount.movePointRight(18).divide(price, 0, RoundingMode.CEILING).toBigIntegerExact();
        return new Quote(amount, "RSD", price, rate.source(), rate.fetchedAt(), wei, expires);
    }
}
