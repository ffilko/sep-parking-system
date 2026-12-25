package crypto.audit;

import crypto.payment.CryptoPayment;
import crypto.payment.CryptoPaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "crypto_payment_events")
public class CryptoPaymentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private CryptoPayment payment;

    @Column(name = "event_type", nullable = false, updatable = false, length = 64)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "previous_status", updatable = false, length = 32)
    private CryptoPaymentStatus previousStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_status", nullable = false, updatable = false, length = 32)
    private CryptoPaymentStatus newStatus;

    @Column(name = "reason", updatable = false, length = 500)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected CryptoPaymentEvent() {}

    public CryptoPaymentEvent(CryptoPayment payment, String eventType,
                              CryptoPaymentStatus previousStatus, String reason) {
        this.payment = payment;
        this.eventType = eventType;
        this.previousStatus = previousStatus;
        this.newStatus = payment.getStatus();
        this.reason = reason;
    }

    public UUID getId() {
        return id;
    }

    public CryptoPayment getPayment() {
        return payment;
    }

    public String getEventType() {
        return eventType;
    }

    public CryptoPaymentStatus getPreviousStatus() {
        return previousStatus;
    }

    public CryptoPaymentStatus getNewStatus() {
        return newStatus;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
