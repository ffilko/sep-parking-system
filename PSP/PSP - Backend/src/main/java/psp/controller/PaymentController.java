package psp.controller;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import psp.dto.PaymentInitRequest;
import psp.dto.PaymentInitResponse;
import psp.dto.PaymentPageResponse;
import psp.service.PaymentService;

import java.util.UUID;

@RestController
public class PaymentController {

	private final PaymentService service;

	public PaymentController(PaymentService service) { this.service = service; }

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
}