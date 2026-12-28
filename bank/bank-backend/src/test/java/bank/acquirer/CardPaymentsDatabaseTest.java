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
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;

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
                // A real web server on a free port, without TLS, so the card page can be requested.
                "--server.port=0", "--server.ssl.enabled=false",
                "--BANK_KEYSTORE=unused", "--BANK_KEYSTORE_PASSWORD=unused",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + System.getenv().getOrDefault("BANK_TEST_DB_USER", "postgres"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("BANK_TEST_DB_PASSWORD", ""),
                "--bank.card.hmac-key=" + Base64.getEncoder().encodeToString(key),
                "--bank.demo.first-password=", "--bank.demo.second-password=",
                "--BANK_ACQUIRER_API_KEY=test", "--BANK_MERCHANT_ID=test", "--BANK_TERMINAL_ID=TERM0001",
                "--BANK_MERCHANT_RECIPIENT=Test",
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
    void reportsTheDecisionToThePspAndSurvivesAFailingPsp() {
        UUID payment = newPayment("10.00", null, 600);
        var decision = cardPayments.authorize(payment, newCard("100.00").form());
        var builder = RestClient.builder();
        var psp = MockRestServiceServer.bindTo(builder).build();
        psp.expect(request -> {
                    assertEquals(URI.create("https://psp.test/report"), request.getURI());
                    assertEquals("test", request.getHeaders().getFirst("X-Acquirer-Api-Key"));
                    String body = ((MockClientHttpRequest) request).getBodyAsString();
                    assertTrue(body.contains("\"status\":\"SUCCESS\""), body);
                    assertTrue(body.contains(decision.globalTransactionId().toString()), body);
                    assertTrue(body.contains("\"stan\"") && body.contains("\"acquirerTimestamp\""), body);
                })
                .andRespond(withServerError());

        new PspNotifier(context.getBean(AcquirerPaymentService.class), context.getBean(AcquirerProperties.class),
                "https://psp.test/report", builder.build()).report(payment);

        psp.verify();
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

        Callable<PaymentResult> click = () -> cardPayments.authorize(payment, card.form());
        var results = submitTogether(card.accountId(), Collections.nCopies(8, click));

        assertEquals(1, results.stream().distinct().count());
        assertEquals(new BigDecimal("900.00"), card.balance());
    }

    @Test
    void parallelPaymentsCannotSpendTheSameMoneyTwice() throws Exception {
        var card = newCard("100.00");
        List<Callable<PaymentResult>> attempts = new ArrayList<>();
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
        List<Callable<PaymentResult>> attempts = new ArrayList<>();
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
        Callable<PaymentResult> attempt = () -> cardPayments.authorize(payment, card.form());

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

    @Test
    void thePspCreatesACardPaymentWithoutAQrCode() {
        var service = context.getBean(AcquirerPaymentService.class);
        var request = createRequest("CARD");

        var created = service.create(request);

        assertNull(created.qrContent());
        assertEquals(PaymentMethod.CARD, created.method());
        assertEquals(created.id(), service.create(request).id());
        var changedMethod = new CreatePaymentRequest(request.pspTransactionId(), request.merchantId(), request.stan(),
                request.pspTimestamp(), request.amount(), request.currency(), request.expiresAt(), "QR", request.recipientAccount());
        assertEquals(HttpStatus.CONFLICT,
                assertThrows(ResponseStatusException.class, () -> service.create(changedMethod)).getStatusCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT,
                assertThrows(ResponseStatusException.class, () -> service.create(createRequest("PAYPAL")))
                        .getStatusCode());
        var qr = service.create(createRequest("QR"));
        assertEquals(PaymentMethod.QR, qr.method());
        assertNotNull(qr.qrContent());
    }

    @Test
    void theCardPageShowsTheFormWithTheStoredAmount() throws Exception {
        UUID payment = newPayment("345.50", null, 600);

        var page = get("/pay/" + payment);

        assertEquals(200, page.statusCode());
        for (String expected : List.of("345,50", "/visa.svg", "/mastercard.svg", "name=\"pan\"",
                "name=\"expiry\"", "name=\"securityCode\"", "name=\"holderName\"", "/card-form.js")) {
            assertTrue(page.body().contains(expected), expected);
        }
        assertFalse(page.body().contains("name=\"amount\""));
        assertEquals("no-store", page.headers().firstValue("Cache-Control").orElseThrow());
        assertTrue(page.headers().firstValue("Content-Security-Policy").orElseThrow()
                .contains("script-src 'self'"));
        for (String file : List.of("/visa.svg", "/mastercard.svg", "/card-form.js", "/card-checkout.css")) {
            assertEquals(200, get(file).statusCode(), file);
        }
    }

    @Test
    void aMalformedSubmissionShowsErrorsWithoutRepeatingTheCardData() throws Exception {
        var card = newCard("100.00");
        UUID payment = newPayment("10.00", null, 600);

        var page = submit(payment, new CardForm(card.pan(), "12/30", "98", "Pera Peric"));

        assertEquals(422, page.statusCode());
        assertTrue(page.body().contains("Sigurnosni kod ima tačno 3 cifre."));
        assertFalse(page.body().contains(card.pan()));
        assertFalse(page.body().contains("value="));
        assertTrue(payments.findResult(payment).isEmpty());
    }

    @Test
    void aSubmittedFormChargesOnceAndSendsTheBuyerBackThroughThePsp() throws Exception {
        var card = newCard("100.00");
        UUID payment = newPayment("10.00", null, 600);

        var first = submit(payment, card.form());
        var second = submit(payment, card.form());

        assertEquals(303, first.statusCode());
        assertEquals("/pay/" + payment, first.headers().firstValue("Location").orElseThrow());
        assertEquals(303, second.statusCode());
        var result = get("/pay/" + payment);
        assertTrue(result.body().contains("http-equiv=\"refresh\" content=\"0;url=" + pspReturn(payment) + "\""));
        assertFalse(result.body().contains("<form"));
        assertEquals(new BigDecimal("90.00"), card.balance());
    }

    @Test
    void anExpiredPaymentAndAQrPaymentDoNotAcceptACard() throws Exception {
        var card = newCard("100.00");
        UUID expired = newPayment("10.00", null, -1);
        UUID qr = newPayment("10.00", qrContent("10.00"), 600);

        assertEquals(303, submit(expired, card.form()).statusCode());
        assertTrue(get("/pay/" + expired).body().contains("content=\"0;url=" + pspReturn(expired) + "\""));
        assertEquals(404, submit(qr, card.form()).statusCode());
        assertTrue(get("/pay/" + qr).body().contains("data:image/png;base64,"));
        assertEquals(new BigDecimal("100.00"), card.balance());
    }

    private static CreatePaymentRequest createRequest(String method) {
        Instant now = Instant.now();
        return new CreatePaymentRequest(UUID.randomUUID(), "test",
                String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)), now, new BigDecimal("15.00"),
                "RSD", now.plusSeconds(600), method, "845000000040484987");
    }

    @Test
    void aQrPaymentCreditsTheConfiguredAccountOnlyOnce() {
        var request = createRequest("QR");
        var payment = context.getBean(AcquirerPaymentService.class).create(request);
        var account = newCard("100.00");
        var qr = context.getBean(MobileQrPayments.class);
        BigDecimal before = receivedBy(request.recipientAccount());

        assertEquals(request.recipientAccount(), new IpsQrCodec().decode(payment.qrContent()).account());
        var decision = qr.confirm(payment.id(), payment.qrContent(), account.accountId());
        assertEquals("SUCCESS", decision.status());
        assertEquals(decision, qr.confirm(payment.id(), payment.qrContent(), account.accountId()));
        assertEquals(0, before.add(request.amount()).compareTo(receivedBy(request.recipientAccount())));
        assertEquals(new BigDecimal("85.00"), account.balance());
    }

    @Test
    void parallelRefundsReturnTheMoneyOnceForCardAndQr() throws Exception {
        var refunds = context.getBean(PaymentRefunds.class);
        var service = context.getBean(AcquirerPaymentService.class);
        var buyer = newCard("100.00");
        var card = service.create(createRequest("CARD"));
        var qr = service.create(createRequest("QR"));
        BigDecimal before = receivedBy(card.recipientAccount());
        cardPayments.authorize(card.id(), buyer.form());
        context.getBean(MobileQrPayments.class).confirm(qr.id(), qr.qrContent(), buyer.accountId());
        assertEquals(new BigDecimal("70.00"), buyer.balance());

        try (var pool = Executors.newFixedThreadPool(8)) {
            for (UUID payment : List.of(card.id(), qr.id())) {
                Callable<PaymentRefunds.Refund> request = () -> refunds.refund(payment);
                var answers = new java.util.HashSet<PaymentRefunds.Refund>();
                for (var answer : pool.invokeAll(Collections.nCopies(8, request))) {
                    answers.add(answer.get());
                }
                assertEquals(1, answers.size());
            }
        }

        assertEquals(new BigDecimal("100.00"), buyer.balance());
        assertEquals(0, before.compareTo(receivedBy(card.recipientAccount())));
    }

    @Test
    void refundsOnlyChargedPaymentsAndOnlyForThePsp() throws Exception {
        var refunds = context.getBean(PaymentRefunds.class);
        var card = newCard("100.00");
        UUID declined = newPayment("10.00", null, 600);
        cardPayments.authorize(declined, card.formWithWrongCvv());

        for (UUID payment : List.of(declined, newPayment("10.00", null, 600), UUID.randomUUID())) {
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> refunds.refund(payment)).getStatusCode());
        }
        assertEquals(new BigDecimal("100.00"), card.balance());
        assertEquals(401, send(HttpRequest.newBuilder(address("/api/acquirer/payments/" + declined + "/refund"))
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode());
    }

    private static BigDecimal receivedBy(String account) {
        return jdbc.sql("SELECT received_rsd FROM merchant_account_balances WHERE account_number = ?")
                .param(account).query(BigDecimal.class).optional().orElse(BigDecimal.ZERO);
    }

    private static HttpResponse<String> get(String path) throws Exception {
        return send(HttpRequest.newBuilder(address(path)));
    }

    private static HttpResponse<String> submit(UUID payment, CardForm form) throws Exception {
        String body = Map.of("pan", form.pan(), "expiry", form.expiry(), "securityCode", form.securityCode(),
                        "holderName", form.holderName()).entrySet().stream()
                .map(field -> field.getKey() + "=" + URLEncoder.encode(field.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return send(HttpRequest.newBuilder(address("/pay/" + payment))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)));
    }

    private static String pspReturn(UUID payment) {
        return context.getBean(PspReturnLink.class).to(context.getBean(AcquirerPaymentService.class).get(payment));
    }

    private static URI address(String path) {
        return URI.create("http://localhost:" + context.getEnvironment().getProperty("local.server.port") + path);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static List<PaymentResult> submitTogether(UUID account, List<Callable<PaymentResult>> attempts)
            throws Exception {
        return submitTogether(account, attempts, () -> {});
    }

    // Holds the account row until every attempt is waiting in its transaction, so that they truly overlap.
    private static List<PaymentResult> submitTogether(UUID account, List<Callable<PaymentResult>> attempts,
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
            var results = new ArrayList<PaymentResult>();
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
                now.plusSeconds(secondsToLive), qrContent == null ? PaymentMethod.CARD : PaymentMethod.QR,
                qrContent, new ExchangeRates.Quote(value, BigDecimal.ONE, "RSD", null), null));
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
