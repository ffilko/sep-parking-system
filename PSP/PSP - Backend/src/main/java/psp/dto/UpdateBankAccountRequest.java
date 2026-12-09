package psp.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateBankAccountRequest(@NotBlank @Size(max = 30) String bankAccount) {}