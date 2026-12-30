package psp.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import psp.service.PayPalPaymentService;

import java.util.UUID;

@RestController
public class PayPalController {

	private final PayPalPaymentService service;

	public PayPalController(PayPalPaymentService service) {
		this.service = service;
	}

	@GetMapping("/api/public/payments/{id}/paypal-return")
	public ResponseEntity<Void> payPalReturn(@PathVariable UUID id,
	                                         @RequestParam(name = "token", required = false) String token) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
				.location(service.handleReturn(id, token)).build();
	}

	@GetMapping("/api/public/payments/{id}/paypal-cancel")
	public ResponseEntity<Void> payPalCancel(@PathVariable UUID id) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
				.location(service.cancelLocation(id)).build();
	}
}