package bank.acquirer;

import bank.BankApplication;
import bank.qr.IpsQrCodec;
import bank.qr.IpsQrPayload;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

// Runs only against a throwaway PostgreSQL database named in BANK_TEST_DB_URL, because it writes test data.
@EnabledIfEnvironmentVariable(named = "BANK_TEST_DB_URL", matches = ".+")
class CardPaymentsDatabaseTest {

    private static ConfigurableApplicationContext context;
    private static JdbcClient jdbc;
    private static PaymentCards cards;
    private static CardPayments cardPayments;
    private static AcquirerPaymentRepository payments;
    private static int cardNumber;

    @BeforeAll
    static void start() {
        String url = System.getenv("BANK_TEST_DB_URL");
        assertFalse(url.matches(".*/bank_db(\\?.*)?"), "Use a throwaway database, not bank_db");
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        context = SpringApplication.run(BankApplication.class,
                "--spring.main.web-application-type=none",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + System.getenv().getOrDefault("BANK_TEST_DB_USER", "postgres"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("BANK_TEST_DB_PASSWORD", ""),
                "--bank.card.hmac-key=" + Base64.getEncoder().encodeToString(key),
                "--bank.demo.first-password=", "--bank.demo.second-password=",
                "--BANK_ACQUIRER_API_KEY=test", "--BANK_MERCHANT_ID=test", "--BANK_TERMINAL_ID=TERM0001",
                "--BANK_MERCHANT_ACCOUNT=000000000000000000", "--BANK_MERCHANT_RECIPIENT=Test",
                "--BANK_PAYMENT_CODE=221", "--BANK_MERCHANT_CATEGORY=7523");
        jdbc = context.getBean(JdbcClient.class);
        cards = context.getBean(PaymentCards.class);
        cardPayments = context.getBean(CardPayments.class);
        payments = context.getBean(AcquirerPaymentRepository.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void reservesFundsOnceAndKeepsTheFirstDecision() {
        var card = newCard("1000.00");
        UUID payment = newPayment("300.00", null, 600);

        var first = cardPayments.authorize(payment, card.form());
        var again = cardPayments.authorize(payment, card.formWithWrongCvv());

        assertEquals("SUCCESS", first.status());
        assertEquals(first, again);
        assertEquals(new BigDecimal("700.00"), card.balance());
    }

    @Test
    void aWrongSecurityCodeUsesUpTheOnlyAttempt() {
        var card = newCard("1000.00");
        UUID payment = newPayment("300.00", null, 600);

        var declined = cardPayments.authorize(payment, card.formWithWrongCvv());

        assertEquals("FAILED", declined.status());
        assertNull(declined.accountId());
        assertEquals(declined, cardPayments.authorize(payment, card.form()));
        assertEquals(new BigDecimal("1000.00"), card.balance());
    }

    @Test
    void declinesAnUnknownCardAnotherExpiryAndInsufficientFunds() {
        var card = newCard("50.00");
        var unknown = new CardForm("4111111111111111", "12/30", "123", "Pera Peric");
        var otherExpiry = new CardForm(card.pan(), "11/30", cards.cvv(card.pan(), "11/30"), "Pera Peric");

        assertEquals("FAILED", cardPayments.authorize(newPayment("10.00", null, 600), unknown).status());
        assertEquals("FAILED", cardPayments.authorize(newPayment("10.00", null, 600), otherExpiry).status());
        assertEquals("FAILED", cardPayments.authorize(newPayment("50.01", null, 600), card.form()).status());
        assertEquals(new BigDecimal("50.00"), card.balance());
    }

    @Test
    void aMalformedFormDoesNotUseUpTheAttempt() {
        var card = newCard("100.00");
        UUID payment = newPayment("10.00", null, 600);
        var malformed = new CardForm(card.pan(), "12/30", "1", "Pera Peric");

        assertThrows(ResponseStatusException.class, () -> cardPayments.authorize(payment, malformed));
        assertTrue(payments.findResult(payment).isEmpty());
        assertEquals("SUCCESS", cardPayments.authorize(payment, card.form()).status());
    }

    @Test
    void refusesExpiredAndQrPaymentsWithoutTouchingTheAccount() {
        var card = newCard("100.00");
        UUID expired = newPayment("10.00", null, -1);
        UUID qr = newPayment("10.00", "qr-" + UUID.randomUUID(), 600);
        var malformed = new CardForm(card.pan(), "12/30", "1", "Pera Peric");

        assertEquals(HttpStatus.GONE,
                assertThrows(ResponseStatusException.class, () -> cardPayments.authorize(expired, card.form()))
                        .getStatusCode());
        assertEquals(HttpStatus.GONE,
                assertThrows(ResponseStatusException.class, () -> cardPayments.authorize(expired, malformed))
                        .getStatusCode());
        assertThrows(ResponseStatusException.class, () -> cardPayments.authorize(qr, card.form()));
        assertTrue(payments.findResult(expired).isEmpty());
        assertEquals(new BigDecimal("100.00"), card.balance());
    }

    @Test
    void aDoubleClickChargesOnce() throws Exception {
        var card = newCard("1000.00");
        UUID payment = newPayment("100.00", null, 600);

        Callable<QrPaymentResult> click = () -> cardPayments.authorize(payment, card.form());
        var results = submitTogether(card.accountId(), Collections.nCopies(8, click));

        assertEquals(1, results.stream().distinct().count());
        assertEquals(new BigDecimal("900.00"), card.balance());
    }

    @Test
    void parallelPaymentsCannotSpendTheSameMoneyTwice() throws Exception {
        var card = newCard("100.00");
        List<Callable<QrPaymentResult>> attempts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            UUID payment = newPayment("80.00", null, 600);
            attempts.add(() -> cardPayments.authorize(payment, card.form()));
        }

        var results = submitTogether(card.accountId(), attempts);

        assertEquals(1, results.stream().filter(result -> result.status().equals("SUCCESS")).count());
        assertEquals(new BigDecimal("20.00"), card.balance());
    }

    // Card and QR payments for one account compete for the same money.
    @Test
    void cardAndQrPaymentsCannotSpendTheSameMoneyTwice() throws Exception {
        var card = newCard("100.00");
        var qr = context.getBean(MobileQrPayments.class);
        List<Callable<QrPaymentResult>> attempts = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            UUID cardPayment = newPayment("80.00", null, 600);
            attempts.add(() -> cardPayments.authorize(cardPayment, card.form()));
            String content = qrContent("80.00");
            UUID qrPayment = newPayment("80.00", content, 600);
            attempts.add(() -> qr.confirm(qrPayment, content, card.accountId()));
        }

        var results = submitTogether(card.accountId(), attempts);

        assertEquals(1, results.stream().filter(result -> result.status().equals("SUCCESS")).count());
        assertEquals(new BigDecimal("20.00"), card.balance());
    }

    @Test
    void qrConfirmationStillWorksAndCannotReadACardDecline() {
        var card = newCard("500.00");
        String content = qrContent("120.00");
        var qr = context.getBean(MobileQrPayments.class);
        UUID qrPayment = newPayment("120.00", content, 600);
        UUID cardPayment = newPayment("10.00", null, 600);
        cardPayments.authorize(cardPayment, card.formWithWrongCvv());

        assertEquals("SUCCESS", qr.confirm(qrPayment, content, card.accountId()).status());
        assertEquals(new BigDecimal("380.00"), card.balance());
        assertThrows(ResponseStatusException.class, () -> qr.result(cardPayment, card.accountId()));
        assertThrows(ResponseStatusException.class, () -> qr.confirm(cardPayment, content, card.accountId()));
    }

    @Test
    void aPaymentThatExpiresWhileWaitingForTheAccountIsNotCharged() {
        var card = newCard("100.00");
        UUID payment = newPayment("10.00", null, 5);
        Callable<QrPaymentResult> attempt = () -> cardPayments.authorize(payment, card.form());

        var failure = assertThrows(ExecutionException.class, () -> submitTogether(card.accountId(), List.of(attempt),
                () -> assertDoesNotThrow(() -> Thread.sleep(5_000))));

        assertEquals(HttpStatus.GONE,
                assertInstanceOf(ResponseStatusException.class, failure.getCause()).getStatusCode());
        assertTrue(payments.findResult(payment).isEmpty());
        assertEquals(new BigDecimal("100.00"), card.balance());
    }

    @Test
    void fundsCanOnlyBeReservedInsideATransaction() {
        var card = newCard("100.00");
        var payment = payments.find(newPayment("10.00", null, 600)).orElseThrow();
        var funds = context.getBean(FundsReservation.class);

        assertThrows(IllegalTransactionStateException.class,
                () -> funds.reserve(payment, card.accountId(), new BigDecimal("10.00")));
        assertEquals(new BigDecimal("100.00"), card.balance());
    }

    private static List<QrPaymentResult> submitTogether(UUID account, List<Callable<QrPaymentResult>> attempts)
            throws Exception {
        return submitTogether(account, attempts, () -> {});
    }

    // Holds the account row until every attempt is waiting in its transaction, so that they truly overlap.
    private static List<QrPaymentResult> submitTogether(UUID account, List<Callable<QrPaymentResult>> attempts,
                                                        Runnable beforeRelease) throws Exception {
        var holder = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        try (var pool = Executors.newFixedThreadPool(attempts.size() + 1)) {
            var started = holder.execute(status -> {
                jdbc.sql("SELECT id FROM bank_accounts WHERE id = ? FOR UPDATE")
                        .param(account).query(UUID.class).single();
                var futures = attempts.stream().map(pool::submit).toList();
                // Asked from another thread, so that the answer is not frozen by the holding transaction.
                assertDoesNotThrow(() -> pool.submit(() -> awaitBlocked(attempts.size())).get());
                beforeRelease.run();
                return futures;
            });
            var results = new ArrayList<QrPaymentResult>();
            for (var attempt : started) {
                results.add(attempt.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }

    private static Void awaitBlocked(int expected) throws InterruptedException {
        for (int check = 0; check < 200; check++) {
            int blocked = jdbc.sql("""
                    SELECT count(*) FROM pg_stat_activity
                    WHERE datname = current_database() AND wait_event_type = 'Lock'
                    """).query(Integer.class).single();
            if (blocked >= expected) {
                return null;
            }
            Thread.sleep(50);
        }
        return fail("The attempts never overlapped");
    }

    private static String qrContent(String amount) {
        String reference = "TERM000126001" + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
        return new IpsQrCodec().encode(new IpsQrPayload("000000000000000000", "Test", new BigDecimal(amount),
                "221", "7523", reference, "Parking"));
    }

    private static UUID newPayment(String amount, String qrContent, long secondsToLive) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        var value = new BigDecimal(amount);
        UUID id = UUID.randomUUID();
        payments.insertIfAbsent(new AcquirerPayment(id, UUID.randomUUID(), "test",
                String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)), now, value, "RSD",
                now.plusSeconds(secondsToLive), qrContent, new ExchangeRates.Quote(value, BigDecimal.ONE, "RSD", null)));
        return id;
    }

    // A fresh account with its own Luhn-valid Visa number.
    private static TestCard newCard(String balance) {
        UUID account = UUID.randomUUID();
        jdbc.sql("INSERT INTO bank_accounts (id, username, password_hash, available_rsd) VALUES (?, ?, 'unused', ?)")
                .params(account, "test-" + account, new BigDecimal(balance)).update();
        String start = "4000" + String.format("%011d", ++cardNumber);
        String pan = "0123456789".chars().mapToObj(digit -> start + (char) digit)
                .filter(candidate -> !new CardForm(candidate, "", "", "").errors(Instant.now()).containsKey("pan"))
                .findFirst().orElseThrow();
        jdbc.sql("INSERT INTO payment_cards (id, account_id, pan_hmac, pan_last4, expiry) VALUES (?, ?, ?, ?, '12/30')")
                .params(UUID.randomUUID(), account, cards.panHmac(pan), pan.substring(pan.length() - 4)).update();
        return new TestCard(account, pan);
    }

    private record TestCard(UUID accountId, String pan) {
        CardForm form() {
            return new CardForm(pan, "12/30", cards.cvv(pan, "12/30"), "Pera Peric");
        }

        CardForm formWithWrongCvv() {
            int wrong = (Integer.parseInt(cards.cvv(pan, "12/30")) + 1) % 1000;
            return new CardForm(pan, "12/30", String.format("%03d", wrong), "Pera Peric");
        }

        BigDecimal balance() {
            return jdbc.sql("SELECT available_rsd FROM bank_accounts WHERE id = ?")
                    .param(accountId).query(BigDecimal.class).single();
        }
    }
}
