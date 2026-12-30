package psp.controller;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import psp.dto.PaymentInitRequest;
import psp.dto.PaymentInitResponse;
import psp.dto.PaymentPageResponse;
import psp.service.PaymentMethodHandler;
import psp.service.PaymentService;
import psp.service.RefundService;
import psp.service.CryptoPaymentService;
import psp.service.BankPaymentStartService;
import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
public class PaymentController {

	private final PaymentService service;
	private final BankPaymentStartService bankPayments;
	private final CryptoPaymentService crypto;
	private final RefundService refunds;
	private final Map<String, PaymentMethodHandler> handlers;

	public PaymentController(
			PaymentService service,
			BankPaymentStartService bankPayments,
			CryptoPaymentService crypto,
			RefundService refunds,
			List<PaymentMethodHandler> handlers) {

		this.service = service;
		this.bankPayments = bankPayments;
		this.crypto = crypto;
		this.refunds = refunds;
		this.handlers = handlers.stream()
				.collect(Collectors.toMap(
						PaymentMethodHandler::code,
						Function.identity()
				));
	}

	@PostMapping("/api/payments/init")
	public PaymentInitResponse init(@RequestHeader("X-Merchant-Id") String merchantId,
	                                @RequestHeader("X-Api-Key") String apiKey,
	                                @Valid @RequestBody PaymentInitRequest req) {
		return service.init(merchantId, apiKey, req);
	}

	@PostMapping("/api/payments/refund")
	public RefundService.Refund refund(@RequestHeader("X-Merchant-Id") String merchantId,
	                                   @RequestHeader("X-Api-Key") String apiKey,
	                                   @Valid @RequestBody RefundRequest request) {
		return refunds.refund(merchantId, apiKey, request.merchantOrderId());
	}

	public record RefundRequest(@NotBlank String merchantOrderId) {}

	@GetMapping("/api/public/payments/{id}")
	public PaymentPageResponse page(@PathVariable UUID id) {
		return service.page(id);
	}

	@PostMapping("/api/public/payments/{id}/method")
	public BankPaymentStartService.CheckoutRedirect start(@PathVariable UUID id,
	                                                     @Valid @RequestBody MethodRequest request) {
		if ("CRYPTO".equals(request.method())) return crypto.start(id);
		PaymentMethodHandler handler = handlers.get(request.method());
		if (handler != null) {
			return handler.start(id);
		}
		return bankPayments.start(id, request.method());
	}

	@PostMapping("/api/crypto/result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void result(@RequestHeader("X-Crypto-Signature") String signature, @RequestBody byte[] payload) {
        crypto.complete(signature, payload);
    }

    public record MethodRequest(@NotBlank String method) {}

	@GetMapping("/api/public/payments/{id}/parking-return")
	public ResponseEntity<Void> parkingReturn(@PathVariable UUID id) {
		return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
				.location(bankPayments.parkingReturn(id)).build();
	}
}
