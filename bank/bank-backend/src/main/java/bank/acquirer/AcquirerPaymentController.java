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
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/acquirer/payments")
class AcquirerPaymentController {

    private final AcquirerPaymentService service;
    private final AcquirerProperties properties;

    AcquirerPaymentController(AcquirerPaymentService service, AcquirerProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @PostMapping
    ResponseEntity<PaymentResponse> create(@RequestHeader(value = "X-Acquirer-Api-Key", required = false) String key,
                                           @Valid @RequestBody CreatePaymentRequest request) {
        authenticate(key);
        return response(service.create(request));
    }

    @GetMapping("/{id}")
    ResponseEntity<PaymentResponse> get(@RequestHeader(value = "X-Acquirer-Api-Key", required = false) String key,
                                        @PathVariable UUID id) {
        authenticate(key);
        return response(service.get(id));
    }

    private void authenticate(String key) {
        if (key == null || !MessageDigest.isEqual(properties.apiKey().getBytes(StandardCharsets.UTF_8),
                key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid acquirer credential");
        }
    }

    private ResponseEntity<PaymentResponse> response(AcquirerPayment payment) {
        URI url = UriComponentsBuilder.fromUri(properties.publicBaseUrl())
                .pathSegment("pay", payment.id().toString()).build().toUri();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new PaymentResponse(payment.id(), url, payment.expiresAt(), service.status(payment),
                        payment.amount()));
    }

    record PaymentResponse(UUID paymentId, URI paymentUrl, Instant expiresAt, String status, BigDecimal amountRsd) {}
}
