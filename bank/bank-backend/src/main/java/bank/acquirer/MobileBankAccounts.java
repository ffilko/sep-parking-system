package bank.acquirer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
class MobileBankAccounts implements ApplicationRunner {

    private final JdbcClient jdbc;
    private final Clock clock;
    private final PaymentCards cards;
    private final String firstPassword;
    private final String secondPassword;
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();

    MobileBankAccounts(JdbcClient jdbc, Clock clock, PaymentCards cards,
                       @Value("${bank.demo.first-password:}") String firstPassword,
                       @Value("${bank.demo.second-password:}") String secondPassword) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.cards = cards;
        this.firstPassword = firstPassword;
        this.secondPassword = secondPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        addDemoAccount("kupac1", firstPassword, "5000.00");
        addDemoAccount("kupac2", secondPassword, "50.00");
        cards.addDemoCards();
    }

    private void addDemoAccount(String username, String password, String balance) {
        if (password.isBlank()) {
            return;
        }
        validatePasswordLength(password);
        jdbc.sql("""
                INSERT INTO bank_accounts (id, username, password_hash, available_rsd)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (username) DO UPDATE SET password_hash = excluded.password_hash
                """).params(UUID.randomUUID(), username, bcrypt.encode(password), new java.math.BigDecimal(balance)).update();
    }

    @Transactional
    public Session login(String username, String password) {
        validatePasswordLength(password);
        var account = jdbc.sql("SELECT id, password_hash FROM bank_accounts WHERE username = ?")
                .param(username).query((row, index) ->
                        new Credentials(row.getObject("id", UUID.class), row.getString("password_hash"))).optional();
        if (account.isEmpty() || !bcrypt.matches(password, account.get().passwordHash())) {
            throw unauthorized();
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant expiresAt = clock.instant().plus(Duration.ofHours(1));
        jdbc.sql("DELETE FROM mobile_bank_sessions WHERE expires_at <= ?")
                .param(Timestamp.from(clock.instant())).update();
        jdbc.sql("INSERT INTO mobile_bank_sessions VALUES (?, ?, ?)")
                .params(hash(token), account.get().id(), Timestamp.from(expiresAt)).update();
        return new Session(token, expiresAt);
    }

    UUID authenticate(String authorization) {
        String token = token(authorization);
        return jdbc.sql("SELECT account_id FROM mobile_bank_sessions WHERE token_hash = ? AND expires_at > ?")
                .params(hash(token), Timestamp.from(clock.instant())).query(UUID.class).optional()
                .orElseThrow(MobileBankAccounts::unauthorized);
    }

    void logout(String authorization) {
        jdbc.sql("DELETE FROM mobile_bank_sessions WHERE token_hash = ?").param(hash(token(authorization))).update();
    }

    private String token(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")
                || !authorization.substring(7).matches("[A-Za-z0-9_-]{43}")) {
            throw unauthorized();
        }
        return authorization.substring(7);
    }

    private void validatePasswordLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password exceeds 72 UTF-8 bytes");
        }
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid banking credentials or session");
    }

    private record Credentials(UUID id, String passwordHash) {}
    record Session(String token, Instant expiresAt) {}
}
