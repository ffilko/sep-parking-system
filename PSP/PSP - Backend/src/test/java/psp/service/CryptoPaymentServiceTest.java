package psp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import psp.common.ApiException;
import psp.model.Client;
import psp.model.PaymentMethod;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.TransactionRepository;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CryptoPaymentServiceTest {
    private final UUID id = UUID.randomUUID();
    private final UUID reference = UUID.randomUUID();
    private final String key = "x".repeat(32);
    private final String hash = "0x" + "f".repeat(64);
    private final Instant minedAt = Instant.now();
    private final AuditService audit = mock(AuditService.class);
    private Transaction payment;
    private CryptoPaymentService service;
    private final tools.jackson.databind.ObjectMapper json = new tools.jackson.databind.ObjectMapper();
    private final String wallet = "0x" + "a".repeat(40);

    @BeforeEach
    void setUp() throws Exception {
        var repo = mock(TransactionRepository.class);
        var client = mock(Client.class);
        when(client.getMerchantId()).thenReturn("parking");
        payment = new Transaction(client, UUID.randomUUID().toString(), Instant.now(), BigDecimal.TEN, "RSD",
                Instant.now().plusSeconds(600));
        payment.setId(id);
        payment.setPaymentMethod(new PaymentMethod("CRYPTO", "Cryptocurrency"));
        payment.setStatus(TransactionStatus.IN_PROGRESS);
        payment.setCryptoReference(reference);
        when(repo.findForPaymentStart(id)).thenReturn(Optional.of(payment));
        payment.recordQuote(wallet, "100", 2, Instant.now().plusSeconds(300));
        service = spy(new CryptoPaymentService(repo, mock(ClientPaymentMethodRepository.class), audit, json,
                URI.create("https://crypto.test"), URI.create("https://checkout.test"), key, "parking", "", ""));
        doReturn(proof(2)).when(service).proof(reference);
    }

    private CryptoPaymentService.Proof proof(int confirmations) {
        return new CryptoPaymentService.Proof(id, reference, "SUCCESS", hash, wallet, "100",
                confirmations, 11155111, minedAt);
    }

    private CryptoPaymentService.Result result(String status, String txHash) {
        return new CryptoPaymentService.Result(id, reference, BigDecimal.TEN, "RSD", status, txHash);
    }

    private void deliver(String secret, CryptoPaymentService.Result result) {
        byte[] payload = json.writeValueAsBytes(result);
        service.complete(java.util.HexFormat.of().formatHex(CryptoPaymentService.signature(secret, payload)), payload);
    }

    @Test
    void rejectsInsufficientDepthEvenWithValidSignature() {
        doReturn(proof(1)).when(service).proof(reference);
        assertThrows(ApiException.class, () -> deliver(key, result("SUCCESS", hash)));
        assertNull(payment.getCallbackAfter());
    }

    @Test
    void recordsHashAndSchedulesParkingOnce() {
        deliver(key, result("SUCCESS", hash));
        deliver(key, result("SUCCESS", hash));
        assertEquals(TransactionStatus.SUCCESS, payment.getStatus());
        assertNotNull(payment.getCallbackAfter());
        assertEquals(hash, payment.getCryptoHash());
        assertEquals(minedAt, payment.getDecidedAt());
        verify(audit).logPaymentFinalized(payment);
        assertThrows(ApiException.class, () -> deliver(key, result("EXPIRED", null)));
    }

    @Test
    void rejectsForgedOrMismatchedNotification() {
        assertThrows(ApiException.class, () -> deliver("wrong", result("SUCCESS", hash)));
        assertThrows(ApiException.class, () -> deliver(key, result("SUCCESS", null)));
        assertThrows(ApiException.class, () -> deliver(key,
                new CryptoPaymentService.Result(id, UUID.randomUUID(), BigDecimal.TEN, "RSD", "SUCCESS", hash)));
        assertEquals(TransactionStatus.IN_PROGRESS, payment.getStatus());
        assertNull(payment.getCallbackAfter());
    }
}
