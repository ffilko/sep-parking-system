package bank.acquirer;

import bank.qr.IpsQrCodec;
import bank.qr.IpsQrImageGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Base64;
import java.util.UUID;

@RestController
class QrPaymentPageController {

    private final AcquirerPaymentService service;
    private final URI pspReturnBase;
    private final IpsQrCodec codec = new IpsQrCodec();
    private final IpsQrImageGenerator generator = new IpsQrImageGenerator();

    QrPaymentPageController(AcquirerPaymentService service,
                            @Value("${bank.psp-return-base-url}") URI pspReturnBase) {
        this.service = service;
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
        String returnUrl = UriComponentsBuilder.fromUri(pspReturnBase)
                .pathSegment("api", "public", "payments", payment.pspTransactionId().toString(), "parking-return")
                .build().toUriString();
        switch (service.status(payment).status()) {
            case "EXPIRED" -> {
                return html(HttpStatus.GONE, "<h1>Zahtev za plaćanje je istekao</h1>", returnUrl);
            }
            case "SUCCESS" -> {
                return html(HttpStatus.OK, "<h1>Plaćanje je potvrđeno</h1>", returnUrl);
            }
            case "FAILED" -> {
                return html(HttpStatus.OK, "<h1>Plaćanje je odbijeno</h1>", returnUrl);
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
                payment.expiresAt(), payment.expiresAt(), image), returnUrl);
    }

    private ResponseEntity<String> html(HttpStatus status, String content, String returnUrl) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body("""
                        <!doctype html>
                        <html lang="sr-Latn"><head><meta charset="UTF-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <title>QR plaćanje</title></head><body><main>%s
                        <p><a href="%s">Vrati se na parking nalog</a></p>
                        </main></body></html>
                        """.formatted(content, HtmlUtils.htmlEscape(returnUrl)));
    }
}
