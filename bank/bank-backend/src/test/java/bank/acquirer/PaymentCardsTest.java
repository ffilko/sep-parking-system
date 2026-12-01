package bank.acquirer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaymentCardsTest {

    // Test key (bytes 0..31); expected values were computed separately with .NET HMACSHA256.
    private final PaymentCards cards = new PaymentCards(null, "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=");

    @Test
    void hashesTheCardNumberWithTheSecretKey() {
        assertEquals("756feecf9a8ca10a54bafcd056fb1820c2b867234ee9c55dd448dda17295af78",
                cards.panHmac("4111111111111111"));

        var otherKey = new PaymentCards(null, "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=");
        assertNotEquals(cards.panHmac("4111111111111111"), otherKey.panHmac("4111111111111111"));
    }

    @Test
    void derivesAThreeDigitCvvFromCardNumberAndExpiry() {
        assertEquals("024", cards.cvv("4111111111111111", "12/30"));
        assertEquals("015", cards.cvv("4111111111111111", "01/32"));
    }

    @Test
    void withoutAKeyAddsNoCardsAndNamesTheMissingSetting() {
        var unconfigured = new PaymentCards(null, "");

        assertDoesNotThrow(unconfigured::addDemoCards);
        var error = assertThrows(IllegalStateException.class, () -> unconfigured.panHmac("4111111111111111"));
        assertEquals("Configure BANK_CARD_HMAC_KEY", error.getMessage());
    }

    @Test
    void rejectsAKeyOfTheWrongLength() {
        assertThrows(IllegalArgumentException.class, () -> new PaymentCards(null, "c2hvcnQ="));
    }
}
