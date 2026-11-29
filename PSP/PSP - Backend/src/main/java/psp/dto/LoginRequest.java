package psp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record LoginRequest(@NotBlank String username, @NotBlank String password, @Pattern(regexp = "^\\d{6}$") String totpCode) {}
