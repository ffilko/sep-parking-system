package psp.dto;

import jakarta.validation.constraints.Pattern;

public record UpdateClientRequest(
		@Pattern(regexp = "^https://\\S{1,480}$") String successUrl,
		@Pattern(regexp = "^https://\\S{1,480}$") String failedUrl,
		@Pattern(regexp = "^https://\\S{1,480}$") String errorUrl,
		@Pattern(regexp = "^https://\\S{1,480}$") String notificationUrl) {}
