package crypto.config;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CryptoPropertiesTest {

    @Test
    void acceptsSepolia() {
        assertTrue(validNetwork(11155111L));
    }

    @Test
    void rejectsEthereumMainnet() {
        assertFalse(validNetwork(1L));
    }

    private boolean validNetwork(long chainId) {
        var settings = new CryptoProperties.Ethereum(
                URI.create("https://rpc.example.org"), chainId, 2, Duration.ofSeconds(5));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(settings).isEmpty();
        }
    }
}
