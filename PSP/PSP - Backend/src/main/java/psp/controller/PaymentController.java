package psp.controller;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import psp.dto.PaymentInitRequest;
import psp.dto.PaymentInitResponse;
import psp.dto.PaymentPageResponse;
import psp.service.PaymentService;
import psp.service.QrPaymentStartService;
import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

@RestController
public class PaymentController {

	private final PaymentService service;
	private final QrPaymentStartService qr;

	public PaymentController(PaymentService service, QrPaymentStartService qr) {
		this.service = service;
		this.qr = qr;
	}

	@PostMapping("/api/payments/init")
	public PaymentInitResponse init(@RequestHeader("X-Merchant-Id") String merchantId,
	                                @RequestHeader("X-Api-Key") String apiKey,
	                                @Valid @RequestBody PaymentInitRequest req) {
		return service.init(merchantId, apiKey, req);
	}

	@GetMapping("/api/public/payments/{id}")
	public PaymentPageResponse page(@PathVariable UUID id) {
		return service.page(id);
	}

	@PostMapping("/api/public/payments/{id}/method")
	public QrPaymentStartService.CheckoutRedirect start(@PathVariable UUID id,
	                                                     @Valid @RequestBody MethodRequest request) {
		return qr.start(id, request.method());
	}

	public record MethodRequest(@NotBlank String method) {}
}
