package psp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import psp.common.ApiException;
import psp.integration.acquirer.AcquirerClient;
import psp.model.Client;
import psp.model.PaymentMethod;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.TransactionRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RefundServiceTest {

    private final PaymentService payments = mock(PaymentService.class);
    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final AcquirerClient bank = mock(AcquirerClient.class);
    private final AuditService audit = mock(AuditService.class);
    private final RefundService service = new RefundService(payments, transactions, bank, audit,
            mock(PlatformTransactionManager.class));

    private final UUID id = UUID.randomUUID();
    private final UUID bankPaymentId = UUID.randomUUID();
    private final Instant refundedAt = Instant.now();
    private Transaction payment;

    @BeforeEach
    void paidByCard() {
        var client = mock(Client.class);
        UUID clientId = UUID.randomUUID();
        when(client.getId()).thenReturn(clientId);
        when(payments.authenticate("parking", "key")).thenReturn(client);
        payment = new Transaction(client, "order", Instant.now(), BigDecimal.TEN, "RSD", Instant.now());
        payment.setId(id);
        payment.setPaymentMethod(new PaymentMethod("CARD", "Card payment"));
        payment.attachBankPayment(bankPaymentId, "https://bank.test/pay/1", BigDecimal.TEN);
        payment.setStatus(TransactionStatus.SUCCESS);
        when(transactions.findByClientIdAndMerchantOrderId(clientId, "order")).thenReturn(Optional.of(payment));
        when(transactions.findForPaymentStart(id)).thenReturn(Optional.of(payment));
    }

    @Test
    void aRepeatedRequestAsksTheBankAndWritesTheAuditOnce() {
        when(bank.refund(bankPaymentId)).thenReturn(refundedAt);

        var first = service.refund("parking", "key", "order");

        assertEquals(refundedAt, first.refundedAt());
        assertEquals(first, service.refund("parking", "key", "order"));
        verify(bank).refund(bankPaymentId);
        verify(audit).log(eq("parking"), eq("PAYMENT_REFUNDED"), eq(id.toString()), eq(true), any());
    }

    @Test
    void aLostBankAnswerLeavesTheRefundOpenForARetry() {
        when(bank.refund(bankPaymentId))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "lost")).thenReturn(refundedAt);

        assertStatus(HttpStatus.SERVICE_UNAVAILABLE, "order");
        assertNull(payment.getRefundedAt());
        assertEquals(refundedAt, service.refund("parking", "key", "order").refundedAt());
    }

    @Test
    void refusesUnpaidUnknownAndUnsupportedTransactions() {
        assertStatus(HttpStatus.NOT_FOUND, "other");
        payment.setPaymentMethod(new PaymentMethod("CRYPTO", "Cryptocurrency"));
        assertStatus(HttpStatus.UNPROCESSABLE_CONTENT, "order");
        payment.setStatus(TransactionStatus.FAILED);
        assertStatus(HttpStatus.CONFLICT, "order");
        verifyNoInteractions(bank);
    }

    private void assertStatus(HttpStatus expected, String order) {
        assertEquals(expected, assertThrows(ApiException.class, () -> service.refund("parking", "key", order))
                .getStatus());
    }
}
