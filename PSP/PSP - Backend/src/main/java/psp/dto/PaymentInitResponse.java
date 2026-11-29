package psp.dto;

import java.time.Instant;
import java.util.UUID;

public record PaymentInitResponse(UUID transactionId, String paymentUrl, Instant expiresAt) {}