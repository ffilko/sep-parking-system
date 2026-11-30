package bank.acquirer;

import bank.qr.IpsQrCodec;
import bank.qr.IpsQrImageGenerator;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.util.Base64;
import java.util.UUID;

@RestController
class QrPaymentPageController {

    private final AcquirerPaymentService service;
    private final IpsQrCodec codec = new IpsQrCodec();
    private final IpsQrImageGenerator generator = new IpsQrImageGenerator();

    QrPaymentPageController(AcquirerPaymentService service) {
        this.service = service;
    }

    @GetMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> page(@PathVariable UUID id) {
        var payment = service.get(id);
        switch (service.status(payment).status()) {
            case "EXPIRED" -> {
                return html(HttpStatus.GONE, "<h1>Zahtjev za plaćanje je istekao</h1>");
            }
            case "SUCCESS" -> {
                return html(HttpStatus.OK, "<h1>Plaćanje je potvrđeno</h1>");
            }
            case "FAILED" -> {
                return html(HttpStatus.OK, "<h1>Plaćanje je odbijeno</h1>");
            }
        }
        var payload = codec.decode(payment.qrContent());
        String image = Base64.getEncoder().encodeToString(generator.png(payload));
        return html(HttpStatus.OK, """
                <h1>IPS SKENIRAJ</h1>
                <p>Primalac: %s</p>
                <p>Iznos: <strong>%s RSD</strong></p>
                <p>Važi do <time datetime="%s">%s</time></p>
                <img src="data:image/png;base64,%s" width="360" height="360" alt="IPS QR kod za uplatu">
                <p>Skeniraj kod mobilnom aplikacijom banke.</p>
                """.formatted(HtmlUtils.htmlEscape(payload.recipient()), payload.amountRsd().toPlainString().replace('.', ','),
                payment.expiresAt(), payment.expiresAt(), image));
    }

    private ResponseEntity<String> html(HttpStatus status, String content) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body("""
                        <!doctype html>
                        <html lang="sr-Latn"><head><meta charset="UTF-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <title>QR plaćanje</title></head><body><main>%s</main></body></html>
                        """.formatted(content));
    }
}
