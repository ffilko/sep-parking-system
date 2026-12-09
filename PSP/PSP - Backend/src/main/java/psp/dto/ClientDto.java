package psp.dto;

import psp.common.BankAccount;
import psp.model.Client;

import java.time.Instant;
import java.util.UUID;

public record ClientDto(UUID id, String name, String username, String merchantId,
                        String successUrl, String failedUrl, String errorUrl, String notificationUrl,
                        String bankAccountMasker, boolean active, Instant createdAt) {
	public static ClientDto from(Client c) {
		return new ClientDto(c.getId(), c.getName(), c.getUser().getUsername(), c.getMerchantId(),
				c.getSuccessUrl(), c.getFailedUrl(), c.getErrorUrl(), c.getNotificationUrl(),
				BankAccount.mask(c.getBankAccount()), c.isActive(), c.getCreatedAt());
	}
}
