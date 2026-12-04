package bank.acquirer;

import bank.qr.IpsQrCodec;
import bank.qr.IpsQrImageGenerator;
import bank.qr.IpsQrPayload;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

@RestController
class QrPaymentPageController {

    private static final DateTimeFormatter DEADLINE = DateTimeFormatter
            .ofPattern("dd.MM.yyyy. HH:mm", Locale.ROOT).withZone(ZoneId.of("Europe/Belgrade"));

    private final AcquirerPaymentService service;
    private final CardPaymentPage cardPage;
    private final URI pspReturnBase;
    private final IpsQrCodec codec = new IpsQrCodec();
    private final IpsQrImageGenerator generator = new IpsQrImageGenerator();

    QrPaymentPageController(AcquirerPaymentService service, CardPaymentPage cardPage,
                            @Value("${bank.psp-return-base-url}") URI pspReturnBase) {
        this.service = service;
        this.cardPage = cardPage;
        if (!"https".equalsIgnoreCase(pspReturnBase.getScheme()) || pspReturnBase.getHost() == null
                || pspReturnBase.getUserInfo() != null || pspReturnBase.getRawQuery() != null
                || pspReturnBase.getRawFragment() != null) {
            throw new IllegalArgumentException("Configure an HTTPS PSP return base URL");
        }
        this.pspReturnBase = pspReturnBase;
    }

    @GetMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> page(@PathVariable UUID id) {
        var payment = service.get(id);
        if (payment.method() == PaymentMethod.CARD) {
            return cardPage.show(payment);
        }
        String returnUrl = UriComponentsBuilder.fromUri(pspReturnBase)
                .pathSegment("api", "public", "payments", payment.pspTransactionId().toString(), "parking-return")
                .build().toUriString();
        var payload = codec.decode(payment.qrContent());
        var view = switch (service.status(payment).status()) {
            case "SUCCESS" -> new PaymentView(HttpStatus.OK, "Plaćanje je potvrđeno",
                    "Status parking sesije možeš da proveriš na svom nalogu.", "success", "✓");
            case "FAILED" -> new PaymentView(HttpStatus.OK, "Plaćanje je odbijeno",
                    "Parking sesija nije aktivirana.", "failed", "!");
            case "EXPIRED" -> new PaymentView(HttpStatus.GONE, "Zahtev za plaćanje je istekao",
                    "Vrati se na parking servis ako želiš da napraviš novi nalog.", "expired", "!");
            default -> new PaymentView(HttpStatus.OK, "IPS SKENIRAJ",
                    "Skeniraj kod mobilnom aplikacijom banke i potvrdi uplatu.", "pending", "");
        };
        String qrArea = view.style().equals("pending") ? qrArea(payment, payload) : "";
        return html(view, HtmlUtils.htmlEscape(payload.recipient()),
                payload.amountRsd().toPlainString().replace('.', ','), returnUrl, qrArea);
    }

    private String qrArea(AcquirerPayment payment, IpsQrPayload payload) {
        String image = Base64.getEncoder().encodeToString(generator.png(payload));
        return """
                <div class="qr-area" data-status-url="/pay/%s/qr-status">
                  <img src="data:image/png;base64,%s" width="360" height="360" alt="IPS QR kod za uplatu">
                  <p>Zahtev važi do <time datetime="%s">%s</time></p>
                </div>
                <script defer src="/qr-checkout-status.js"></script>
                """.formatted(payment.id(), image, payment.expiresAt(), DEADLINE.format(payment.expiresAt()));
    }

    @GetMapping(value = "/pay/{id}/qr-status", produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> qrStatus(@PathVariable UUID id) {
        var payment = service.get(id);
        if (payment.method() != PaymentMethod.QR) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "QR payment not found");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.status(payment).status());
    }

    private ResponseEntity<String> html(PaymentView view, String recipient, String amount, String returnUrl, String qrArea) {
        String mark = view.mark().isEmpty() ? "" :
                "<span class=\"status-mark\" aria-hidden=\"true\">" + view.mark() + "</span>";
        return ResponseEntity.status(view.httpStatus()).cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body("""
                        <!doctype html>
                        <html lang="sr-Latn"><head><meta charset="UTF-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <title>%s · Parking banka</title>
                        <link rel="stylesheet" href="/qr-checkout.css"></head>
                        <body>
                          <header class="site-header"><div class="site-header-inner">
                            <span class="site-mark" aria-hidden="true">P</span><strong>Parking banka</strong>
                          </div></header>
                          <main class="checkout">
                            <section class="payment-card %s" aria-labelledby="payment-title">
                              <header class="payment-heading">%s<h1 id="payment-title">%s</h1><p>%s</p></header>
                              <dl class="payment-details">
                                <div><dt>Primalac</dt><dd>%s</dd></div>
                                <div><dt>Iznos</dt><dd class="amount">%s <span>RSD</span></dd></div>
                              </dl>
                              %s
                              <a class="return-button" href="%s">Vrati se na parking nalog</a>
                            </section>
                          </main>
                        </body></html>
                        """.formatted(view.title(), view.style(), mark, view.title(), view.description(),
                        recipient, amount, qrArea, HtmlUtils.htmlEscape(returnUrl)));
    }

    private record PaymentView(HttpStatus httpStatus, String title, String description, String style, String mark) {}
}
