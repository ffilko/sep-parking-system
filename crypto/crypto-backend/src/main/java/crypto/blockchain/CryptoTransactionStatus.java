package crypto.blockchain;

public enum CryptoTransactionStatus {
    PENDING,
    CONFIRMING,
    CONFIRMED,
    FAILED,
    INVALID,
    REPLACED
}
