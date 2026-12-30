package psp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import psp.common.ApiException;
import psp.controller.BankNotificationController;
import psp.integration.acquirer.AcquirerClient;
import psp.integration.acquirer.AcquirerClient.PaymentResponse;
import psp.integration.parking.ParkingCallbackClient;
import psp.model.Client;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.TransactionRepository;
import psp.security.CryptoService;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BankReportTest {

    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final AcquirerClient bank = mock(AcquirerClient.class);
    private final AuditService audit = mock(AuditService.class);
    private final ParkingCallbackClient parking = mock(ParkingCallbackClient.class);
    private final BankPaymentReconciliation reconciliation = new BankPaymentReconciliation(transactions, bank,
            parking, mock(CryptoService.class), audit, mock(PlatformTransactionManager.class));

    private final UUID id = UUID.randomUUID();
    private final UUID bankPaymentId = UUID.randomUUID();
    private final Instant expiresAt = Instant.now().plusSeconds(900).truncatedTo(ChronoUnit.MICROS);
    private Transaction payment;

    @BeforeEach
    void startedPayment() {
        payment = new Transaction(mock(Client.class), "order", Instant.now(), new BigDecimal("45.00"), "RSD",
                expiresAt);
        payment.setId(id);
        payment.startBankPayment("bank-merchant", "123456", Instant.now(), "845000000040484987");
        payment.setStatus(TransactionStatus.IN_PROGRESS);
        payment.attachBankPayment(bankPaymentId, "https://bank.test/pay/1", new BigDecimal("45.00"));
        when(transactions.findForPaymentStart(id)).thenReturn(Optional.of(payment));
    }

    @Test
    void aReportedSuccessFinishesThePaymentAndSchedulesTheParkingCallback() {
        reconciliation.applyBankReport(report(id, "123456", "45.00"));

        assertEquals(TransactionStatus.SUCCESS, payment.getStatus());
        assertNotNull(payment.getCallbackAfter());
    }

    // The first delivery finishes only after the second one has started, so one by one they would never both succeed.
    @Test
    void aSlowParkingAnswerDoesNotHoldBackOtherCallbacks() {
        when(parking.configured()).thenReturn(true);
        when(parking.accepts(any())).thenReturn(true);
        var other = new Transaction(payment.getClient(), "1", Instant.now(), new BigDecimal("45.00"), "RSD", expiresAt);
        UUID otherId = UUID.randomUUID();
        other.setId(otherId);
        payment.setMerchantOrderId("2");
        for (var paid : List.of(payment, other)) {
            paid.recordBankResult(TransactionStatus.SUCCESS, UUID.randomUUID(), Instant.now(), Instant.now());
        }
        when(transactions.findForPaymentStart(otherId)).thenReturn(Optional.of(other));
        when(transactions.dueCallbacks(any(), any())).thenReturn(List.of(id, otherId));
        var bothStarted = new CountDownLatch(2);
        doAnswer(call -> {
            bothStarted.countDown();
            if (!bothStarted.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("The other callback is waiting");
            }
            return null;
        }).when(parking).deliver(any(), any());

        reconciliation.notifyParking();

        assertNotNull(payment.getCallbackDeliveredAt());
        assertNotNull(other.getCallbackDeliveredAt());
    }

    @Test
    void theParkingCallbackCarriesTheTimeOfTheBankDecision() {
        var report = report(id, "123456", "45.00");
        payment.setMerchantOrderId(UUID.randomUUID().toString());
        when(parking.configured()).thenReturn(true);
        when(parking.accepts(any())).thenReturn(true);
        when(transactions.dueCallbacks(any(), any())).thenReturn(List.of(id));

        reconciliation.applyBankReport(report);
        reconciliation.notifyParking();

        var sent = ArgumentCaptor.forClass(ParkingCallbackClient.Result.class);
        verify(parking).deliver(any(), sent.capture());
        assertEquals(report.acquirerTimestamp(), sent.getValue().decidedAt());
    }

    @Test
    void aReportedDeclineIsAuditedOnlyOnce() {
        var decline = new PaymentResponse(bankPaymentId, URI.create("https://bank.test/pay/1"), expiresAt, "FAILED",
                new BigDecimal("45.00"), new BigDecimal("45.00"), "RSD", id, "123456",
                UUID.randomUUID(), Instant.now());

        reconciliation.applyBankReport(decline);
        reconciliation.applyBankReport(decline);

        assertEquals(TransactionStatus.FAILED, payment.getStatus());
        verify(audit).logPaymentFinalized(payment);
    }

    @Test
    void aReportThatDoesNotMatchChangesNothing() {
        assertStatus(HttpStatus.CONFLICT, report(id, "654321", "45.00"));
        assertStatus(HttpStatus.CONFLICT, report(id, "123456", "1.00"));

        assertEquals(TransactionStatus.IN_PROGRESS, payment.getStatus());
        assertNull(payment.getCallbackAfter());
    }

    @Test
    void aReportForAnUnknownPaymentIsRejected() {
        assertStatus(HttpStatus.NOT_FOUND, report(UUID.randomUUID(), "123456", "45.00"));
    }

    @Test
    void aReportWithoutTheBankKeyIsNotRead() {
        var untouched = mock(BankPaymentReconciliation.class);
        var controller = new BankNotificationController(bank, untouched, mock(AuditService.class));

        var error = assertThrows(ApiException.class,
                () -> controller.paymentStatus("wrong", report(id, "123456", "45.00")));

        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatus());
        verifyNoInteractions(untouched);
    }

    private void assertStatus(HttpStatus expected, PaymentResponse report) {
        assertEquals(expected, assertThrows(ApiException.class, () -> reconciliation.applyBankReport(report))
                .getStatus());
    }

    private PaymentResponse report(UUID transactionId, String stan, String amount) {
        return new PaymentResponse(bankPaymentId, URI.create("https://bank.test/pay/1"), expiresAt, "SUCCESS",
                new BigDecimal(amount), new BigDecimal("45.00"), "RSD", transactionId, stan,
                UUID.randomUUID(), Instant.now());
    }
}
