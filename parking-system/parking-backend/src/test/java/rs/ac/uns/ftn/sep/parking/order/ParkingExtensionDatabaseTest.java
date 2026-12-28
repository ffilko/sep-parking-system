package rs.ac.uns.ftn.sep.parking.order;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import rs.ac.uns.ftn.sep.parking.ParkingBackendApplication;
import rs.ac.uns.ftn.sep.parking.order.PaymentCallbackController.PaymentCallbackRequest;
import rs.ac.uns.ftn.sep.parking.order.PaymentCallbackController.PaymentStatus;
import rs.ac.uns.ftn.sep.parking.psp.PspClient;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Runs only against a throwaway PostgreSQL database named in PARKING_TEST_DB_URL, because it writes test data.
@EnabledIfEnvironmentVariable(named = "PARKING_TEST_DB_URL", matches = ".+")
class ParkingExtensionDatabaseTest {

    @TempDir
    static Path folder;
    private static ConfigurableApplicationContext context;
    private static JdbcClient jdbc;
    private static ParkingExtensionService extensions;
    private static ParkingOrderService orders;
    private static PaymentCallbackService callbacks;

    private long ownerId;

    @BeforeAll
    static void start() throws Exception {
        String url = System.getenv("PARKING_TEST_DB_URL");
        assertFalse(url.matches(".*/parking_db(\\?.*)?"), "Use a throwaway database, not parking_db");
        Path truststore = folder.resolve("empty.p12");
        KeyStore empty = KeyStore.getInstance("PKCS12");
        empty.load(null, null);
        try (var out = Files.newOutputStream(truststore)) {
            empty.store(out, "unused".toCharArray());
        }
        context = SpringApplication.run(ParkingBackendApplication.class, "--server.port=0",
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + System.getenv().getOrDefault("PARKING_TEST_DB_USER", "postgres"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("PARKING_TEST_DB_PASSWORD", ""),
                "--parking.psp.base-url=https://psp.test", "--parking.psp.merchant-id=test",
                "--parking.psp.api-key=test", "--parking.psp.truststore=" + truststore,
                "--parking.psp.truststore-password=unused",
                // The tests run the refunds themselves.
                "--parking.refund.delay-ms=3600000");
        jdbc = context.getBean(JdbcClient.class);
        extensions = context.getBean(ParkingExtensionService.class);
        orders = context.getBean(ParkingOrderService.class);
        callbacks = context.getBean(PaymentCallbackService.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    void paidExtensionMovesTheExpiryOnceEvenWhenTheCallbackRepeats() {
        var session = activeSession(180, 2);

        var extension = extensions.request(ownerId, session.id(), 60);
        assertEquals(session.expiresAt(), expiry(session.id()), "Unpaid extension must not change the session");
        pay(extension, "tx-extension", PaymentStatus.SUCCESS);
        pay(extension, "tx-extension", PaymentStatus.SUCCESS);

        assertEquals(session.expiresAt().plus(Duration.ofMinutes(60)), expiry(session.id()));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM parking_sessions WHERE owner_id = ?")
                .param(ownerId).query(Integer.class).single());
        assertEquals(session.id(), orders.getStatus(ownerId, extension.id()).session().id());
        assertEquals(session.expiresAt(), orders.getStatus(ownerId, extension.id()).previousExpiresAt());
    }

    @Test
    void failedExtensionKeepsThePaidTimeAndAllowsANewAttempt() {
        var session = activeSession(180, 2);
        var failed = extensions.request(ownerId, session.id(), 60);

        pay(failed, "tx-failed", PaymentStatus.FAILED);

        assertEquals(session.expiresAt(), expiry(session.id()));
        assertNotEquals(failed.id(), extensions.request(ownerId, session.id(), 60).id());
    }

    @Test
    void parallelRequestsShareOneOrder() throws Exception {
        var session = activeSession(180, 2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> extensions.request(ownerId, session.id(), 60));
            var second = executor.submit(() -> extensions.request(ownerId, session.id(), 60));
            assertEquals(first.get().id(), second.get().id());
        }
        assertStatus(HttpStatus.CONFLICT, session.id(), 120);
    }

    @Test
    void enforcesZoneRules() {
        assertStatus(HttpStatus.CONFLICT, activeSession(180, 0).id(), 60);
        assertStatus(HttpStatus.BAD_REQUEST, activeSession(120, 2).id(), 61);

        var once = activeSession(240, 1);
        pay(extensions.request(ownerId, once.id(), 60), "tx-once", PaymentStatus.SUCCESS);
        assertStatus(HttpStatus.CONFLICT, once.id(), 60);
    }

    @Test
    void offersOnlyTheRemainingHoursAndTheOpenExtension() {
        var session = activeSession(200, 2);
        assertEquals(List.of(60, 120), session.extensionMinutes());
        assertNull(session.openExtensionOrderId());

        var extension = extensions.request(ownerId, session.id(), 60);
        assertEquals(extension.id(), firstSession().openExtensionOrderId());

        pay(extension, "tx-offer", PaymentStatus.SUCCESS);
        assertEquals(List.of(60), firstSession().extensionMinutes());
        assertNull(firstSession().openExtensionOrderId());

        assertEquals(List.of(), activeSession(180, 0).extensionMinutes());
        assertEquals(List.of(120), ParkingExtensionService.allowedMinutes(
                Instant.EPOCH, Instant.EPOCH.plusSeconds(3600), 90, 180, 1, 0));
    }

    private ParkingOrderStatusResponse.Session firstSession() {
        return orders.list(ownerId).getLast().session();
    }

    @Test
    void rejectsExpiredAndForeignSessions() {
        var session = activeSession(180, 2);
        long owner = ownerId;
        activeSession(180, 2);
        assertStatus(HttpStatus.NOT_FOUND, session.id(), 60);

        ownerId = owner;
        jdbc.sql("UPDATE parking_sessions SET expires_at = now() WHERE id = ?").param(session.id()).update();
        assertStatus(HttpStatus.CONFLICT, session.id(), 60);
    }

    @Test
    void doesNotStartPaymentForAnExtensionOfAnExpiredSession() {
        var session = activeSession(180, 2);
        var extension = extensions.request(ownerId, session.id(), 60);
        jdbc.sql("UPDATE parking_orders SET previous_expires_at = now() WHERE id = ?").param(extension.id()).update();

        var error = assertThrows(ResponseStatusException.class,
                () -> context.getBean(ParkingPaymentService.class).start(ownerId, extension.id()));
        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
    }

    private void assertStatus(HttpStatus expected, Long sessionId, int minutes) {
        var error = assertThrows(ResponseStatusException.class,
                () -> extensions.request(ownerId, sessionId, minutes));
        assertEquals(expected, error.getStatusCode());
    }

    // A new buyer with a new zone and one paid hour.
    private ParkingOrderStatusResponse.Session activeSession(int maxMinutes, int maxExtensions) {
        ownerId = jdbc.sql("INSERT INTO parking_users (email, password_hash, created_at) VALUES (?, 'x', now()) RETURNING id")
                .param(UUID.randomUUID() + "@example.test").query(Long.class).single();
        long zoneId = jdbc.sql("""
                INSERT INTO parking_zones (name, hourly_rate, currency, min_duration_minutes, max_duration_minutes, max_extensions)
                VALUES ('Test', 120, 'RSD', 60, ?, ?) RETURNING id
                """).params(maxMinutes, maxExtensions).query(Long.class).single();
        long vehicleId = jdbc.sql("INSERT INTO vehicles (registration_plate, owner_id) VALUES ('NS-1', ?) RETURNING id")
                .param(ownerId).query(Long.class).single();
        var order = orders.create(ownerId, zoneId, vehicleId, 60);
        pay(orders.getStatus(ownerId, order.id()), "tx-" + order.id(), PaymentStatus.SUCCESS);
        return orders.getStatus(ownerId, order.id()).session();
    }

    @Test
    void lateCallbackExtendsWhenThePaymentWasMadeBeforeTheExpiry() {
        var extension = extensionOfASessionExpiredMinutesAgo(10);
        Instant oldExpiry = expiry(extension.sessionId());

        pay(extension.order(), "tx-late", PaymentStatus.SUCCESS, oldExpiry.minusSeconds(1));

        assertEquals(oldExpiry.plus(Duration.ofMinutes(60)), expiry(extension.sessionId()));
        assertEquals(List.of("PENDING_PAYMENT", "PAID"), history(extension.order().id()));
    }

    @Test
    void paymentMadeAtTheExpiryIsRefundedEvenWhenTheCallbackRepeats() {
        var extension = extensionOfASessionExpiredMinutesAgo(10);
        Instant oldExpiry = expiry(extension.sessionId());

        pay(extension.order(), "tx-too-late", PaymentStatus.SUCCESS, oldExpiry);
        pay(extension.order(), "tx-too-late", PaymentStatus.SUCCESS, oldExpiry);

        assertRefunded(extension, oldExpiry);
        assertThrows(ResponseStatusException.class,
                () -> pay(extension.order(), "tx-too-late", PaymentStatus.FAILED, oldExpiry));
    }

    @Test
    void timelyPaymentIsRefundedWhenTheBoughtTimeHasAlreadyPassed() {
        var extension = extensionOfASessionExpiredMinutesAgo(61);
        Instant oldExpiry = expiry(extension.sessionId());

        pay(extension.order(), "tx-useless", PaymentStatus.SUCCESS, oldExpiry.minusSeconds(1));

        assertRefunded(extension, oldExpiry);
    }

    @Test
    void timelyPaymentIsRefundedWhenTheVehicleAlreadyHasALaterSession() {
        var extension = extensionOfASessionExpiredMinutesAgo(10);
        Instant oldExpiry = expiry(extension.sessionId());
        var next = orders.create(ownerId, extension.order().zoneId(), extension.order().vehicleId(), 60);
        pay(orders.getStatus(ownerId, next.id()), "tx-next", PaymentStatus.SUCCESS);

        pay(extension.order(), "tx-conflict", PaymentStatus.SUCCESS, oldExpiry.minusSeconds(1));

        assertRefunded(extension, oldExpiry);
    }

    @Test
    void refundIsRepeatedUntilThePspConfirmsItAndThenStops() {
        var extension = extensionOfASessionExpiredMinutesAgo(10);
        Long orderId = extension.order().id();
        pay(extension.order(), "tx-refund", PaymentStatus.SUCCESS, Instant.now());
        String reference = jdbc.sql("SELECT payment_reference FROM parking_orders WHERE id = ?")
                .param(orderId).query(UUID.class).single().toString();
        var psp = mock(PspClient.class);
        when(psp.refund(reference)).thenThrow(new IllegalStateException("lost answer")).thenReturn(Instant.now());
        var refunds = new ParkingRefunds(context.getBean(ParkingOrderRepository.class), psp,
                context.getBean(PlatformTransactionManager.class));

        refunds.requestDueRefunds();
        refunds.requestDueRefunds();
        verify(psp, times(1)).refund(reference);
        assertEquals(ParkingOrder.Status.REFUND_PENDING, orders.getStatus(ownerId, orderId).status());

        jdbc.sql("UPDATE parking_orders SET refund_after = now() WHERE id = ?").param(orderId).update();
        refunds.requestDueRefunds();
        refunds.requestDueRefunds();
        verify(psp, times(2)).refund(reference);
        assertEquals(List.of("PENDING_PAYMENT", "REFUND_PENDING", "REFUNDED"), history(orderId));

        pay(extension.order(), "tx-refund", PaymentStatus.SUCCESS, Instant.now());
        assertEquals(ParkingOrder.Status.REFUNDED, orders.getStatus(ownerId, orderId).status());
    }

    @Test
    void warnsInTheLastFiveMinutesAndAnExtensionMovesTheWarning() {
        var session = activeSession(180, 2);
        assertEquals(List.of(), orders.listExpiring(ownerId));

        expiresIn(session.id(), 4);
        var warning = orders.listExpiring(ownerId);
        assertEquals(List.of(session.id()), warning.stream().map(order -> order.session().id()).toList());
        assertEquals(List.of(60, 120), warning.getFirst().session().extensionMinutes());
        assertEquals(List.of(), orders.listExpiring(-1), "Only the owner is warned");

        pay(extensions.request(ownerId, session.id(), 60), "tx-warning", PaymentStatus.SUCCESS);
        assertEquals(List.of(), orders.listExpiring(ownerId));

        expiresIn(session.id(), 4);
        assertEquals(1, orders.listExpiring(ownerId).size(), "The extension order must not repeat the warning");
        expiresIn(session.id(), -1);
        assertEquals(List.of(), orders.listExpiring(ownerId));
    }

    private void expiresIn(Long sessionId, int minutes) {
        jdbc.sql("UPDATE parking_sessions SET expires_at = now() + make_interval(mins => ?) WHERE id = ?")
                .params(minutes, sessionId).update();
    }

    private record Extension(ParkingOrderStatusResponse order, Long sessionId) {}

    private Extension extensionOfASessionExpiredMinutesAgo(int minutes) {
        var session = activeSession(180, 2);
        var order = extensions.request(ownerId, session.id(), 60);
        jdbc.sql("""
                UPDATE parking_sessions SET starts_at = now() - make_interval(mins => ? + 60),
                    expires_at = now() - make_interval(mins => ?) WHERE id = ?
                """).params(minutes, minutes, session.id()).update();
        return new Extension(order, session.id());
    }

    private void assertRefunded(Extension extension, Instant oldExpiry) {
        assertEquals(oldExpiry, expiry(extension.sessionId()));
        assertEquals(ParkingOrder.Status.REFUND_PENDING, orders.getStatus(ownerId, extension.order().id()).status());
        assertEquals(List.of("PENDING_PAYMENT", "REFUND_PENDING"), history(extension.order().id()));
    }

    private List<String> history(Long orderId) {
        return jdbc.sql("SELECT status FROM parking_order_status_changes WHERE order_id = ? ORDER BY position")
                .param(orderId).query(String.class).list();
    }

    private void pay(ParkingOrderStatusResponse order, String transactionId, PaymentStatus status) {
        pay(order, transactionId, status, Instant.now());
    }

    private void pay(ParkingOrderStatusResponse order, String transactionId, PaymentStatus status, Instant decidedAt) {
        callbacks.confirm(new PaymentCallbackRequest(order.id(), transactionId, status,
                order.totalPrice(), order.currency(), null, decidedAt));
    }

    private Instant expiry(Long sessionId) {
        return jdbc.sql("SELECT expires_at FROM parking_sessions WHERE id = ?")
                .param(sessionId).query(java.sql.Timestamp.class).single().toInstant();
    }
}
