package bank.acquirer;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Every payment URL of the bank starts here; the payment method decides which page the buyer sees. */
@RestController
class PaymentPageController {

    private final AcquirerPaymentService service;
    private final CardPaymentPage cardPage;
    private final QrPaymentPage qrPage;

    PaymentPageController(AcquirerPaymentService service, CardPaymentPage cardPage, QrPaymentPage qrPage) {
        this.service = service;
        this.cardPage = cardPage;
        this.qrPage = qrPage;
    }

    @GetMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> page(@PathVariable UUID id) {
        var payment = service.get(id);
        return switch (payment.method()) {
            case CARD -> cardPage.show(payment);
            case QR -> qrPage.show(payment);
        };
    }
}
