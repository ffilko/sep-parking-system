package bank.acquirer;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CardFormTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    @Test
    void acceptsVisaAndMastercardNumbers() {
        // 13 and 16 digit Visa, both Mastercard ranges, and a number typed with spaces.
        for (String pan : List.of("4222222222222", "4111111111111111", "5555555555554444",
                "2223003122003222", " 4111 1111 1111 1111 ")) {
            assertEquals(Map.of(), form(pan, "12/30", "123", "Pera Perić").errors(NOW), pan);
        }
    }

    @Test
    void rejectsMistypedAndMalformedNumbers() {
        for (String pan : List.of("4111111111111112", "411111111111", "41111111111111111111",
                "4111-1111-1111-1111", "411111111111111a", "")) {
            assertEquals("Broj kartice nije ispravan.", error("pan", form(pan, "12/30", "123", "Pera Perić")), pan);
        }
    }

    @Test
    void rejectsAValidNumberOfAnotherCardBrand() {
        // American Express passes the Luhn check but is not accepted.
        assertEquals("Prihvatamo samo Visa i Mastercard kartice.",
                error("pan", form("378282246310005", "12/30", "123", "Pera Perić")));
    }

    @Test
    void requiresTheExpiryAsMonthAndTwoDigitYear() {
        for (String expiry : List.of("13/30", "00/30", "1/30", "12/2030", "12-30", "")) {
            assertEquals("Unesi datum u formatu MM/YY.",
                    error("expiry", form("4111111111111111", expiry, "123", "Pera Perić")), expiry);
        }
    }

    @Test
    void keepsACardValidUntilItsMonthEndsInBelgrade() {
        var card = form("4111111111111111", "12/26", "123", "Pera Perić");

        assertEquals(Map.of(), card.errors(Instant.parse("2026-12-31T22:59:59Z")));
        assertEquals("Kartica je istekla.",
                card.errors(Instant.parse("2026-12-31T23:00:00Z")).get("expiry"));
    }

    @Test
    void requiresAThreeDigitSecurityCode() {
        for (String code : List.of("12", "1234", "12a", "")) {
            assertNotNull(error("securityCode", form("4111111111111111", "12/30", code, "Pera Perić")), code);
        }
    }

    @Test
    void requiresAPlausibleHolderName() {
        for (String name : List.of("Đorđe Čučić-Šaš", "Mary O'Neil", "Al")) {
            assertEquals(Map.of(), form("4111111111111111", "12/30", "123", name).errors(NOW), name);
        }
        for (String name : List.of("", "A", "Pera 2", "--", "A".repeat(27))) {
            assertNotNull(error("holderName", form("4111111111111111", "12/30", "123", name)), name);
        }
    }

    @Test
    void reportsEveryMissingField() {
        assertEquals(Set.of("pan", "expiry", "securityCode", "holderName"),
                form(null, null, null, null).errors(NOW).keySet());
    }

    @Test
    void neverPrintsCardData() {
        assertEquals("CardForm[hidden]", form("4111111111111111", "12/30", "123", "Pera Perić").toString());
    }

    private static CardForm form(String pan, String expiry, String securityCode, String holderName) {
        return new CardForm(pan, expiry, securityCode, holderName);
    }

    private static String error(String field, CardForm form) {
        return form.errors(NOW).get(field);
    }
}
