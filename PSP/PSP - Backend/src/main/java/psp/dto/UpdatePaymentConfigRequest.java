package psp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdatePaymentConfigRequest(@NotBlank @Size(max = 4000) String config) {}