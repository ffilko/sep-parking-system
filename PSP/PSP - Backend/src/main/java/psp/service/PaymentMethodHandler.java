package psp.service;

import java.util.UUID;

public interface PaymentMethodHandler {
	String code();
	BankPaymentStartService.CheckoutRedirect start(UUID transactionId);
	default void validateConfig(String plainConfig) {}
}
