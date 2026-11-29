package psp.dto;

import java.util.UUID;

public record CreateClientResponse(UUID id, String name, String username, String temporaryPassword,
                                   String merchantId, String apiKey, String callbackSecret) {}

