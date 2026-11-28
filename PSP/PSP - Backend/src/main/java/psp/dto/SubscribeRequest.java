package psp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubscribeRequest(
		@NotBlank String code,
		@Size(max = 4000) String config) {}
