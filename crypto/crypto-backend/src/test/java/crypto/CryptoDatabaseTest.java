package crypto;

import crypto.audit.CryptoPaymentEvent;
import crypto.audit.CryptoPaymentEventRepository;
import crypto.blockchain.CryptoTransaction;
import crypto.blockchain.CryptoTransactionRepository;
import crypto.blockchain.CryptoTransactionStatus;
import crypto.common.ApiException;
import crypto.merchant.CryptoMerchant;
import crypto.merchant.CryptoMerchantInitializer;
import crypto.merchant.CryptoMerchantService;
import crypto.merchant.CryptoMerchantRepository;
import crypto.outbox.OutboxEvent;
import crypto.outbox.OutboxEventRepository;
import crypto.payment.CryptoPayment;
import crypto.payment.CryptoPaymentRepository;
import crypto.payment.CryptoPaymentStatus;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.SpringApplication;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

// Flyway runs before the test transaction. Use a dedicated, empty PostgreSQL database.
@EnabledIfEnvironmentVariable(named = "CRYPTO_TEST_DB_URL", matches = ".+")
class CryptoDatabaseTest {

    @Test
    void persistsAndReloadsCheckoutWithRelatedEvents() {
        String url = System.getenv("CRYPTO_TEST_DB_URL");
        assertTrue(url.matches("jdbc:postgresql://[^/]+/crypto_test_db"), "Use crypto_test_db");
        try (var context = SpringApplication.run(CryptoApplication.class,
                "--spring.main.web-application-type=none",
                "--crypto.psp.shared-secret=",
                "--crypto.ethereum.rpc-url=",
                "--crypto.merchant-wallet=0x" + "2".repeat(40),
                "--spring.datasource.url=" + url,
                "--spring.datasource.username=" + System.getenv().getOrDefault("CRYPTO_TEST_DB_USER", "postgres"),
                "--spring.datasource.password=" + System.getenv().getOrDefault("CRYPTO_TEST_DB_PASSWORD", ""))) {
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                checkRepositories(context);
                checkParkingMerchant(context);
            });
        }
    }

    private void checkParkingMerchant(ApplicationContext context) {
        var service = context.getBean(CryptoMerchantService.class);
        var initializer = context.getBean(CryptoMerchantInitializer.class);
        var merchants = context.getBean(CryptoMerchantRepository.class);
        var args = new DefaultApplicationArguments();
        String id = "PARKING_SERVICE";
        var parking = service.requireActive(id);
        assertEquals("Parking Service", parking.getName());
        assertEquals("0x" + "2".repeat(40), parking.getWalletAddress());
        assertEquals(11155111L, parking.getChainId());
        initializer.run(args);
        assertEquals(parking.getId(), service.requireActive(id).getId());

        var em = SharedEntityManagerCreator.createSharedEntityManager(context.getBean(EntityManagerFactory.class));
        em.createQuery("update CryptoMerchant set active = false where merchantId = :id")
                .setParameter("id", id).executeUpdate();
        em.clear();
        initializer.run(args);
        assertFalse(merchants.findByMerchantId(id).orElseThrow().isActive());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ApiException.class, () -> service.requireActive(id)).getStatus());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ApiException.class, () -> service.requireActive("UNKNOWN")).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ApiException.class, () -> service.requireActive(" ")).getStatus());
    }

    private void checkRepositories(ApplicationContext context) {
        var merchants = context.getBean(CryptoMerchantRepository.class);
        var payments = context.getBean(CryptoPaymentRepository.class);
        var transfers = context.getBean(CryptoTransactionRepository.class);
        var events = context.getBean(CryptoPaymentEventRepository.class);
        var outbox = context.getBean(OutboxEventRepository.class);
        var em = SharedEntityManagerCreator.createSharedEntityManager(context.getBean(EntityManagerFactory.class));
        var page = PageRequest.of(0, 10);
        var now = Instant.now();
        var later = now.plusSeconds(600);
        var merchant = merchants.save(new CryptoMerchant("PARKING", "Parking", "0x" + "1".repeat(40), 11155111));
        var quote = new CryptoPayment.Quote(new BigDecimal("240.00"), "RSD", new BigDecimal("240000"),
                "TEST", now, new BigInteger("1000000000000000"), now.plusSeconds(300));
        var payment = payments.save(new CryptoPayment(merchant, UUID.randomUUID(), UUID.randomUUID(),
                "a".repeat(64), quote, 2));
        String hash = "0x" + "B".repeat(64);
        var transfer = transfers.save(new CryptoTransaction(payment, hash));
        events.save(new CryptoPaymentEvent(payment, "PAYMENT_CREATED", null, null));
        var message = outbox.save(new OutboxEvent(payment, "TEST_EVENT", "{\"test\": true}"));
        em.flush();
        em.clear();

        var id = payment.getId();
        assertEquals(merchant.getId(), merchants.findByMerchantId("PARKING").orElseThrow().getId());
        assertTrue(merchants.findByMerchantIdAndActiveTrue("PARKING").isPresent());
        var loaded = payments.findForUpdate(id).orElseThrow();
        assertEquals(merchant.getWalletAddress(), loaded.getMerchant().getWalletAddress());
        assertEquals(quote.expectedAmountWei(), loaded.getExpectedAmountWei());
        assertEquals(id, payments.findByAttemptId(payment.getAttemptId()).orElseThrow().getId());
        assertEquals(id, payments.findByPaymentReference(payment.getPaymentReference()).orElseThrow().getId());
        assertEquals(id, payments.findByCheckoutTokenHash(payment.getCheckoutTokenHash()).orElseThrow().getId());
        assertEquals(id, payments.findFirstByPspTransactionIdOrderByCreatedAtDescIdDesc(
                payment.getPspTransactionId()).orElseThrow().getId());
        assertTrue(payments.dueForExpiry(now, page).isEmpty());
        assertEquals(List.of(id), payments.dueForExpiry(later, page));

        var found = transfers.findByChainIdAndTransactionHash(11155111, hash).orElseThrow();
        assertEquals(transfer.getId(), found.getId());
        assertEquals(List.of(found), transfers.findByPaymentIdOrderByDetectedAtAscIdAsc(id));
        assertEquals(List.of(found), transfers.findByStatusOrderByDetectedAtAscIdAsc(
                CryptoTransactionStatus.PENDING, page));
        var event = events.findByPaymentIdOrderByCreatedAtAscIdAsc(id, page).getFirst();
        assertNull(event.getPreviousStatus());
        assertEquals(CryptoPaymentStatus.WAITING_FOR_PAYMENT, event.getNewStatus());

        assertTrue(outbox.dueForDelivery(now.minusSeconds(1), page).isEmpty());
        assertEquals(List.of(message.getId()), outbox.dueForDelivery(later, page));
        var due = outbox.findDueForUpdate(message.getId(), later).orElseThrow();
        assertEquals(message.getPayload(), due.getPayload());
        assertNull(due.getProcessedAt());
        transfers.findById(transfer.getId()).orElseThrow().defer(Instant.EPOCH);
        em.flush();
        assertEquals(List.of(transfer.getId()), transfers.dueChecks());
        assertEquals(id, payments.findLockedByCheckoutTokenHash("a".repeat(64)).orElseThrow().getId());
        var checkout = context.getBean(crypto.payment.CheckoutService.class);
        String token = "test-checkout";
        assertEquals(1, payments.lockQuotes(merchant.getChainId()));
        assertEquals(List.of(quote.expectedAmountWei()), payments.reservedAmounts(merchant.getChainId(),
                merchant.getWalletAddress(), quote.expectedAmountWei().subtract(BigInteger.ONE), quote.expectedAmountWei()));
        var unique = crypto.payment.CheckoutService.allocate(quote, payments, merchant.getChainId(),
                merchant.getWalletAddress());
        assertEquals(quote.expectedAmountWei().subtract(BigInteger.ONE), unique.expectedAmountWei());
        var second = payments.save(new CryptoPayment(merchant, UUID.randomUUID(), UUID.randomUUID(),
                "6f0700c2c137ccda419e8eaa801214bf6c84c8517c5a04993354a0078e41948c", unique, 2));
        var cancelled = checkout.checkout(token, null, true);
        assertEquals(CryptoPaymentStatus.CANCELLED, cancelled.status());
        assertEquals(cancelled, checkout.checkout(token, null, true));
        em.flush();
        assertEquals(2, outbox.count());
        assertEquals(CryptoPaymentStatus.CANCELLED, second.getStatus());
    }
}
