package psp.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import psp.dto.CreatePaymentMethodRequest;
import psp.dto.PaymentMethodDto;
import psp.dto.SetActiveRequest;
import psp.service.PaymentMethodAdminService;

import java.util.List;

@RestController
@RequestMapping("/api/admin/payment-methods")
public class PaymentMethodAdminController {

	private final PaymentMethodAdminService service;

	public PaymentMethodAdminController(PaymentMethodAdminService service) { this.service = service; }

	@GetMapping
	public List<PaymentMethodDto> list() { return service.list(); }

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PaymentMethodDto create(@Valid @RequestBody CreatePaymentMethodRequest req) {
		return service.create(req);
	}

	@PatchMapping("/{code}/active")
	public PaymentMethodDto setActive(@PathVariable String code, @Valid @RequestBody SetActiveRequest req) {
		return service.setActive(code, req.active());
	}
}
