package psp.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import psp.dto.*;
import psp.service.ClientAdminService;
import psp.service.ClientPaymentMethodService;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/clients")
public class ClientAdminController {

	private final ClientAdminService service;
	private final ClientPaymentMethodService paymentMethodService;

	public ClientAdminController(ClientAdminService service, ClientPaymentMethodService paymentMethodService) {
		this.service = service;
		this.paymentMethodService = paymentMethodService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public CreateClientResponse create(@Valid @RequestBody CreateClientRequest req) {
		return service.create(req);
	}

	@GetMapping
	public List<ClientDto> list() { return service.list(); }

	@GetMapping("/{id}")
	public ClientDto get(@PathVariable UUID id) { return service.get(id); }

	@PatchMapping("/{id}/active")
	public ClientDto setActive(@PathVariable UUID id, @Valid @RequestBody SetActiveRequest req) {
		return service.setActive(id, req.active());
	}

	@PostMapping("/{id}/rotate-credentials")
	public RotatedCredentialsResponse rotate(@PathVariable UUID id) {
		return service.rotateCredentials(id);
	}

	@GetMapping("/{id}/payment-methods")
	public List<ClientPaymentMethodDto> paymentMethods(@PathVariable UUID id) {
		return paymentMethodService.list(id);
	}
}
