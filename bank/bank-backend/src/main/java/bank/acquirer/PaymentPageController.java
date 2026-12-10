package bank.acquirer;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.util.UUID;

/** Every payment URL of the bank starts here; the payment method decides which page the buyer sees. */
@RestController
class PaymentPageController {

    private final AcquirerPaymentService service;
    private final CardPaymentPage cardPage;
    private final QrPaymentPage qrPage;
    private final PspReturnLink returnLink;

    PaymentPageController(AcquirerPaymentService service, CardPaymentPage cardPage, QrPaymentPage qrPage,
                          PspReturnLink returnLink) {
        this.service = service;
        this.cardPage = cardPage;
        this.qrPage = qrPage;
        this.returnLink = returnLink;
    }

    @GetMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> page(@PathVariable UUID id) {
        var payment = service.get(id);
        // Specification step 6: once the bank has decided, the buyer goes back through the PSP,
        // which picks the parking success, failed or error page; the bank shows no result page.
        if (!"PENDING".equals(service.status(payment).status())) {
            return backToPsp(HtmlUtils.htmlEscape(returnLink.to(payment)));
        }
        return switch (payment.method()) {
            case CARD -> cardPage.show(payment);
            case QR -> qrPage.show(payment);
        };
    }

    // Not a 303: the card form arrives here by redirect, and browsers block a form's redirect to another
    // site under the card page's "form-action 'self'". A meta refresh is a new navigation, so it may leave.
    private static ResponseEntity<String> backToPsp(String url) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("Content-Security-Policy", "default-src 'none'")
                .header("Referrer-Policy", "no-referrer")
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body("""
                        <!doctype html>
                        <html lang="sr-Latn"><head><meta charset="UTF-8">
                        <meta http-equiv="refresh" content="0;url=%s">
                        <title>Povratak na parking servis</title></head>
                        <body><p><a href="%s">Nastavi na parking servis</a></p></body></html>
                        """.formatted(url, url));
    }
}
