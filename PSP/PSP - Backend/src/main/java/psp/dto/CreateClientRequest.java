package psp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateClientRequest(
		@NotBlank @Size(max = 150) String name,
		@NotBlank @Size(min = 3, max = 100) String username,
		@Pattern(regexp = "^https://\\S{1,480}$") String successUrl,
		@Pattern(regexp = "^https://\\S{1,480}$") String failedUrl,
		@Pattern(regexp = "^https://\\S{1,480}$") String errorUrl,
		@Pattern(regexp = "^https://\\S{1,480}$") String notificationUrl) {}
