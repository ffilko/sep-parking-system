package bank.acquirer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The bank page where the buyer types the card data: shows the form and receives it. */
@RestController
class CardPaymentPage {

    private static final DateTimeFormatter DEADLINE = DateTimeFormatter
            .ofPattern("dd.MM.yyyy. HH:mm", Locale.ROOT).withZone(ZoneId.of("Europe/Belgrade"));
    // Only the bank's own files may load and the form may post only to the bank, so injected content cannot take card data.
    private static final String CONTENT_SECURITY_POLICY = "default-src 'none'; style-src 'self'; script-src 'self'; "
            + "img-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'";

    private final AcquirerPaymentService service;
    private final CardPayments cardPayments;
    private final AcquirerProperties properties;
    private final Clock clock;
    private final URI pspReturnBase;

    CardPaymentPage(AcquirerPaymentService service, CardPayments cardPayments, AcquirerProperties properties,
                    Clock clock, @Value("${bank.psp-return-base-url}") URI pspReturnBase) {
        this.service = service;
        this.cardPayments = cardPayments;
        this.properties = properties;
        this.clock = clock;
        this.pspReturnBase = pspReturnBase;
    }

    // GET /pay/{id} is shared with QR payments and arrives here through QrPaymentPageController.
    ResponseEntity<String> show(AcquirerPayment payment) {
        return render(payment, Map.of(), HttpStatus.OK);
    }

    @PostMapping(value = "/pay/{id}", produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<String> pay(@PathVariable UUID id,
                               @RequestParam(required = false) String pan,
                               @RequestParam(required = false) String expiry,
                               @RequestParam(required = false) String securityCode,
                               @RequestParam(required = false) String holderName) {
        var form = new CardForm(pan, expiry, securityCode, holderName);
        try {
            cardPayments.authorize(id, form);
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode() == HttpStatus.BAD_REQUEST) {
                return render(service.get(id), form.errors(clock.instant()), HttpStatus.UNPROCESSABLE_CONTENT);
            }
            // An expired payment goes to the page below, which says so.
            if (exception.getStatusCode() != HttpStatus.GONE) {
                throw exception;
            }
        }
        // Redirect after posting, so that reloading the result does not send the card data again.
        return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
                .location(URI.create("/pay/" + id)).build();
    }

    private ResponseEntity<String> render(AcquirerPayment payment, Map<String, String> errors, HttpStatus formStatus) {
        var view = switch (service.status(payment).status()) {
            case "SUCCESS" -> new View(HttpStatus.OK, "Plaćanje je potvrđeno",
                    "Status parking sesije možeš da proveriš na svom nalogu.", "success", "✓");
            case "FAILED" -> new View(HttpStatus.OK, "Plaćanje je odbijeno",
                    "Parking sesija nije aktivirana.", "failed", "!");
            case "EXPIRED" -> new View(HttpStatus.GONE, "Zahtev za plaćanje je istekao",
                    "Vrati se na parking servis ako želiš da napraviš novi nalog.", "expired", "!");
            default -> new View(formStatus, "Plaćanje karticom",
                    "Unesi podatke sa svoje kartice. Imaš jedan pokušaj plaćanja.", "pending", "");
        };
        String amount = money(payment.quote().amountRsd().toPlainString());
        String mark = view.mark().isEmpty() ? "" :
                "<span class=\"status-mark\" aria-hidden=\"true\">" + view.mark() + "</span>";
        String original = "RSD".equals(payment.currency()) ? "" : "<div><dt>Iznos naloga</dt><dd>"
                + money(payment.amount().toPlainString()) + " " + HtmlUtils.htmlEscape(payment.currency())
                + "</dd></div>";
        String formArea = view.style().equals("pending") ? form(payment, errors, amount) : "";
        String returnUrl = UriComponentsBuilder.fromUri(pspReturnBase)
                .pathSegment("api", "public", "payments", payment.pspTransactionId().toString(), "parking-return")
                .build().toUriString();

        return ResponseEntity.status(view.httpStatus()).cacheControl(CacheControl.noStore())
                .header("Content-Security-Policy", CONTENT_SECURITY_POLICY)
                .header("Referrer-Policy", "no-referrer")
                .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
                .body("""
                        <!doctype html>
                        <html lang="sr-Latn"><head><meta charset="UTF-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1">
                        <title>%s · Parking banka</title>
                        <link rel="stylesheet" href="/qr-checkout.css">
                        <link rel="stylesheet" href="/card-checkout.css"></head>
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
                                %s
                              </dl>
                              %s
                              <a class="return-button" href="%s">Vrati se na parking nalog</a>
                            </section>
                          </main>
                        </body></html>
                        """.formatted(view.title(), view.style(), mark, view.title(), view.description(),
                        HtmlUtils.htmlEscape(properties.recipient()), amount, original, formArea,
                        HtmlUtils.htmlEscape(returnUrl)));
    }

    // The amount is only text on the page; the bank always charges the stored one.
    private String form(AcquirerPayment payment, Map<String, String> errors, String amount) {
        return """
                <ul class="card-brands" aria-label="Prihvaćene kartice">
                  <li><img src="/visa.svg" width="48" height="30" alt="Visa"></li>
                  <li><img src="/mastercard.svg" width="48" height="30" alt="Mastercard"></li>
                </ul>
                <form class="card-form" method="post" action="/pay/%s">
                  %s
                  <div class="field-row">
                    %s
                    %s
                  </div>
                  %s
                  <button type="submit">Plati %s RSD</button>
                  <p class="deadline">Zahtev važi do <time datetime="%s">%s</time></p>
                </form>
                <script src="/card-form.js" defer></script>
                """.formatted(payment.id(),
                field("pan", "Broj kartice", "inputmode=\"numeric\" autocomplete=\"cc-number\" maxlength=\"23\"", errors),
                field("expiry", "Važi do (MM/YY)",
                        "inputmode=\"numeric\" autocomplete=\"cc-exp\" maxlength=\"5\" placeholder=\"MM/YY\"", errors),
                field("securityCode", "Sigurnosni kod (CVV)",
                        "type=\"password\" inputmode=\"numeric\" autocomplete=\"cc-csc\" maxlength=\"3\"", errors),
                field("holderName", "Ime na kartici", "autocomplete=\"cc-name\" maxlength=\"26\"", errors),
                amount, payment.expiresAt(), DEADLINE.format(payment.expiresAt()));
    }

    // Typed values are never written back into the page.
    private static String field(String name, String label, String attributes, Map<String, String> errors) {
        String error = errors.getOrDefault(name, "");
        return """
                <div class="field">
                  <label for="%1$s">%2$s</label>
                  <input id="%1$s" name="%1$s" required %3$s aria-describedby="%1$s-error"%4$s>
                  <p class="field-error" id="%1$s-error" aria-live="polite">%5$s</p>
                </div>
                """.formatted(name, label, attributes, error.isEmpty() ? "" : " aria-invalid=\"true\"", error);
    }

    private static String money(String plain) {
        return plain.replace('.', ',');
    }

    private record View(HttpStatus httpStatus, String title, String description, String style, String mark) {}
}
