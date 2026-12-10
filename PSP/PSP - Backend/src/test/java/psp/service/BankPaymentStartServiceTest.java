package psp.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import psp.common.ApiException;
import psp.integration.acquirer.AcquirerClient;
import psp.model.Client;
import psp.model.ClientPaymentMethod;
import psp.model.PaymentMethod;
import psp.model.Transaction;
import psp.model.TransactionStatus;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.TransactionRepository;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BankPaymentStartServiceTest {

    private static final String PARKING = "https://parking.test/parking-nalozi";

    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final ClientPaymentMethodRepository methods = mock(ClientPaymentMethodRepository.class);
    private final AcquirerClient bank = mock(AcquirerClient.class);
    private final BankPaymentReconciliation reconciliation = mock(BankPaymentReconciliation.class);
    private final Client client = mock(Client.class);
    private final BankPaymentStartService service = new BankPaymentStartService(transactions, methods, bank,
            reconciliation, mock(AuditService.class), mock(PlatformTransactionManager.class), URI.create(PARKING));

    private final UUID id = UUID.randomUUID();
    private final String orderId = UUID.randomUUID().toString();
    private final PaymentMethod card = new PaymentMethod("CARD", "Card payment");
    private Transaction payment;

    @BeforeEach
    void createPayment() {
        when(client.getId()).thenReturn(UUID.randomUUID());
        when(client.getMerchantId()).thenReturn("parking");
        when(client.getBankAccount()).thenReturn("845000000040484987");
        when(client.isActive()).thenReturn(true);
        when(bank.merchantIdFor("parking")).thenReturn("bank-merchant");
        payment = new Transaction(client, orderId, Instant.now(), new BigDecimal("100.00"), "RSD",
                Instant.now().plusSeconds(900));
        payment.setId(id);
        when(transactions.findById(id)).thenReturn(Optional.of(payment));
        when(transactions.findForPaymentStart(id)).thenReturn(Optional.of(payment));
        when(methods.findByClientId(any())).thenReturn(List.of(new ClientPaymentMethod(client, card, null)));
    }

    @Test
    void cardReturnUsesTheConfiguredSuccessUrl() {
        when(client.getSuccessUrl()).thenReturn("https://shop.test/paid/{merchantOrderId}");
        startedCardPayment();
        payment.setStatus(TransactionStatus.SUCCESS);

        assertEquals(URI.create("https://shop.test/paid/" + orderId), service.parkingReturn(id));
    }

    @Test
    void cardReturnAsksTheBankBeforeChoosingTheUrl() {
        when(client.getSuccessUrl()).thenReturn("https://shop.test/paid/{merchantOrderId}");
        UUID bankPaymentId = startedCardPayment();

        service.parkingReturn(id);

        verify(reconciliation).refreshForReturn(id, bankPaymentId);
    }

    @Test
    void rejectedCardPaymentEndsInErrorAndUsesTheErrorUrl() {
        when(client.getErrorUrl()).thenReturn("https://shop.test/error/{merchantOrderId}");
        bankFailsWith(HttpStatus.UNPROCESSABLE_CONTENT);

        var redirect = service.start(id, "CARD");

        assertEquals(TransactionStatus.ERROR, payment.getStatus());
        assertEquals(URI.create("https://shop.test/error/" + orderId), redirect.paymentUrl());
    }

    @Test
    void rejectedPaymentWithoutAnErrorUrlStillEndsAndReturnsToTheOrder() {
        bankFailsWith(HttpStatus.UNPROCESSABLE_CONTENT);

        var redirect = service.start(id, "CARD");

        assertEquals(TransactionStatus.ERROR, payment.getStatus());
        assertEquals(URI.create(PARKING + "/" + orderId), redirect.paymentUrl());
    }

    @Test
    void temporaryBankFailureKeepsThePaymentOpen() {
        bankFailsWith(HttpStatus.SERVICE_UNAVAILABLE);

        assertThrows(ApiException.class, () -> service.start(id, "CARD"));

        assertEquals(TransactionStatus.IN_PROGRESS, payment.getStatus());
        when(client.getBankAccount()).thenReturn("845000000040485084");
        assertEquals("845000000040484987", BankPaymentStartService.bankRequest(payment).recipientAccount());
    }

    private UUID startedCardPayment() {
        UUID bankPaymentId = UUID.randomUUID();
        payment.setPaymentMethod(card);
        payment.setStatus(TransactionStatus.IN_PROGRESS);
        payment.attachBankPayment(bankPaymentId, "https://bank.test/pay/1", payment.getAmount());
        return bankPaymentId;
    }

    private void bankFailsWith(HttpStatus status) {
        when(bank.create(any())).thenThrow(new ApiException(status, "bank"));
    }
}
