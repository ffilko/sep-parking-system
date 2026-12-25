package crypto.payment;

public enum CryptoPaymentStatus {
    WAITING_FOR_PAYMENT,
    SUBMITTED,
    CONFIRMING,
    SUCCESS,
    FAILED,
    EXPIRED,
    CANCELLED,
    MANUAL_REVIEW
}
