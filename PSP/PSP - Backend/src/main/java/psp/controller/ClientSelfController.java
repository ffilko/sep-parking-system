package psp.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import psp.dto.*;
import psp.service.ClientPaymentMethodService;
import psp.service.ClientSelfService;

import java.util.List;

@RestController
@RequestMapping("/api/client")
public class ClientSelfController {

	private final ClientSelfService selfService;
	private final ClientPaymentMethodService paymentMethodService;

	public ClientSelfController(ClientSelfService selfService, ClientPaymentMethodService paymentMethodService) {
		this.selfService = selfService;
		this.paymentMethodService = paymentMethodService;
	}

	@GetMapping("/me")
	public ClientDto me(Authentication auth) { return selfService.me(auth.getName()); }

	@PutMapping("/me")
	public ClientDto update(Authentication auth, @Valid @RequestBody UpdateClientRequest req) {
		return selfService.update(auth.getName(), req);
	}

	@GetMapping("/payment-methods")
	public List<ClientPaymentMethodDto> methods(Authentication auth) {
		return paymentMethodService.list(selfService.clientIdOf(auth.getName()));
	}

	@PostMapping("/payment-methods")
	@ResponseStatus(HttpStatus.CREATED)
	public ClientPaymentMethodDto subscribe(Authentication auth, @Valid @RequestBody SubscribeRequest req) {
		paymentMethodService.validateConfig(req.code(), req.config());
		return paymentMethodService.subscribe(selfService.clientIdOf(auth.getName()), req);
	}

	@PatchMapping("/payment-methods/{code}/active")
	public ClientPaymentMethodDto setActive(Authentication auth, @PathVariable String code, @Valid @RequestBody SetActiveRequest req) {
		return paymentMethodService.setActive(selfService.clientIdOf(auth.getName()), code, req.active());
	}

	@PutMapping("/me/bank-account")
	public ClientDto updateBankAccount(Authentication auth, @Valid @RequestBody UpdateBankAccountRequest req) {
		return selfService.updateBankAccount(auth.getName(), req.bankAccount());
	}

	@PutMapping("/payment-methods/{code}/config")
	public ClientPaymentMethodDto updateConfig(Authentication auth, @PathVariable String code,
	                                           @Valid @RequestBody UpdatePaymentConfigRequest req) {
		paymentMethodService.validateConfig(code, req.config());
		return paymentMethodService.updateConfig(selfService.clientIdOf(auth.getName()), code, req.config());
	}
}
