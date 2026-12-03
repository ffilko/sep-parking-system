package bank.acquirer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Component
class PaymentCards {

    // Published test card numbers, never real ones.
    private static final Map<String, String> DEMO_PANS = Map.of(
            "kupac1", "4111111111111111",
            "kupac2", "5555555555554444");
    private static final String DEMO_EXPIRY = "12/30";

    private final JdbcClient jdbc;
    private final SecretKeySpec key;

    PaymentCards(JdbcClient jdbc, @Value("${bank.card.hmac-key:}") String base64Key) {
        this.jdbc = jdbc;
        this.key = base64Key.isBlank() ? null : secretKey(base64Key);
    }

    void addDemoCards() {
        if (key == null) {
            return;
        }
        DEMO_PANS.forEach((username, pan) -> jdbc.sql("""
                INSERT INTO payment_cards (id, account_id, pan_hmac, pan_last4, expiry)
                SELECT ?, id, ?, ?, ? FROM bank_accounts WHERE username = ?
                ON CONFLICT (pan_hmac) DO NOTHING
                """).params(UUID.randomUUID(), panHmac(pan), pan.substring(pan.length() - 4), DEMO_EXPIRY, username)
                .update());
    }

    // The account behind the card; empty when the number, expiry or CVV is wrong.
    Optional<UUID> account(String pan, String expiry, String securityCode) {
        return jdbc.sql("SELECT account_id FROM payment_cards WHERE pan_hmac = ? AND expiry = ?")
                .params(panHmac(pan), expiry).query(UUID.class).optional()
                .filter(account -> MessageDigest.isEqual(
                        cvv(pan, expiry).getBytes(StandardCharsets.UTF_8),
                        securityCode.getBytes(StandardCharsets.UTF_8)));
    }

    String panHmac(String pan) {
        return HexFormat.of().formatHex(hmac("pan:" + pan));
    }

    // shortcut: one key, separated by the "pan:"/"cvv:" prefixes; a real bank keeps two keys inside an HSM.
    String cvv(String pan, String expiry) {
        int number = ByteBuffer.wrap(hmac("cvv:" + pan + "|" + expiry)).getInt();
        return String.format(Locale.ROOT, "%03d", Math.floorMod(number, 1000));
    }

    private byte[] hmac(String message) {
        if (key == null) {
            throw new IllegalStateException("Configure BANK_CARD_HMAC_KEY");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static SecretKeySpec secretKey(String base64Key) {
        byte[] bytes = Base64.getDecoder().decode(base64Key);
        if (bytes.length != 32) {
            throw new IllegalArgumentException("BANK_CARD_HMAC_KEY must be Base64 of exactly 32 bytes");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    // Run by hand to see the demo cards: their CVVs depend on your key and are stored nowhere.
    public static void main(String[] args) {
        var cards = new PaymentCards(null, Objects.requireNonNull(System.getenv("BANK_CARD_HMAC_KEY"),
                "Set BANK_CARD_HMAC_KEY"));
        DEMO_PANS.forEach((username, pan) -> System.out.printf("%s  %s  %s  CVV %s%n",
                username, pan, DEMO_EXPIRY, cards.cvv(pan, DEMO_EXPIRY)));
    }
}
