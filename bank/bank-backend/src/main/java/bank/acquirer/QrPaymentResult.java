package bank.acquirer;

import java.time.Instant;
import java.util.UUID;

record QrPaymentResult(UUID accountId, UUID globalTransactionId, String status, Instant decidedAt) {}
