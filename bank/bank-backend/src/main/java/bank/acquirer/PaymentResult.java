package bank.acquirer;

import java.time.Instant;
import java.util.UUID;

record PaymentResult(UUID accountId, UUID globalTransactionId, String status, Instant decidedAt) {}
