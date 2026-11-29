package psp.dto;

public record LoginResponse(String token, boolean mustChangePassword, boolean mfaSetupRequired) {}