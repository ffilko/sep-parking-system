package bank.acquirer;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

@RestController
@RequestMapping("/api/acquirer/payments")
class AcquirerPaymentController {

    private final AcquirerPaymentService service;
    private final AcquirerProperties properties;
    private final PaymentRefunds refunds;

    AcquirerPaymentController(AcquirerPaymentService service, AcquirerProperties properties,
                              PaymentRefunds refunds) {
        this.service = service;
        this.properties = properties;
        this.refunds = refunds;
    }

    @PostMapping
    ResponseEntity<PaymentStatusReport> create(@RequestHeader(value = "X-Acquirer-Api-Key", required = false) String key,
                                               @Valid @RequestBody CreatePaymentRequest request) {
        authenticate(key);
        return response(service.create(request));
    }

    @GetMapping("/{id}")
    ResponseEntity<PaymentStatusReport> get(@RequestHeader(value = "X-Acquirer-Api-Key", required = false) String key,
                                            @PathVariable UUID id) {
        authenticate(key);
        return response(service.get(id));
    }

    @PostMapping("/{id}/refund")
    PaymentRefunds.Refund refund(@RequestHeader(value = "X-Acquirer-Api-Key", required = false) String key,
                                 @PathVariable UUID id) {
        authenticate(key);
        return refunds.refund(id);
    }

    private void authenticate(String key) {
        if (key == null || !MessageDigest.isEqual(properties.apiKey().getBytes(StandardCharsets.UTF_8),
                key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid acquirer credential");
        }
    }

    private ResponseEntity<PaymentStatusReport> response(AcquirerPayment payment) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(PaymentStatusReport.of(payment, service.status(payment), properties.publicBaseUrl()));
    }
}
