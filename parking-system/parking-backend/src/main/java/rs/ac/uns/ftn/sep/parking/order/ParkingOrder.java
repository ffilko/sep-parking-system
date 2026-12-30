package rs.ac.uns.ftn.sep.parking.order;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import rs.ac.uns.ftn.sep.parking.auth.ParkingUser;
import rs.ac.uns.ftn.sep.parking.vehicle.Vehicle;
import rs.ac.uns.ftn.sep.parking.zone.ParkingPriceResponse;
import rs.ac.uns.ftn.sep.parking.zone.ParkingZone;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "parking_orders")
public class ParkingOrder {

    public enum Status {
        PENDING_PAYMENT,
        PAID,
        PAYMENT_FAILED,
        // Paid, but the parking could not be extended any more, so the buyer gets the money back.
        REFUND_PENDING,
        REFUNDED
    }

    /** One entry of the status history; decidedAt is the payment or refund time reported by the PSP. */
    @Embeddable
    public record StatusChange(
            @Enumerated(EnumType.STRING) @Column(nullable = false, length = 32) Status status,
            @Column(name = "changed_at", nullable = false) Instant changedAt,
            @Column(name = "decided_at") Instant decidedAt) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_reference", unique = true, updatable = false)
    private UUID paymentReference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false, updatable = false)
    private ParkingUser owner;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_id", nullable = false, updatable = false)
    private ParkingZone zone;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vehicle_id", nullable = false, updatable = false)
    private Vehicle vehicle;

    @Column(name = "duration_minutes", nullable = false, updatable = false)
    private int durationMinutes;

    @Column(name = "effective_duration_minutes", nullable = false, updatable = false)
    private long effectiveDurationMinutes;

    @Column(name = "billable_hours", nullable = false, updatable = false)
    private int billableHours;

    @Column(name = "hourly_rate", nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal hourlyRate;

    @Column(name = "total_price", nullable = false, updatable = false, precision = 18, scale = 2)
    private BigDecimal totalPrice;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Status status;

    @Column(name = "psp_transaction_id", length = 255)
    private String pspTransactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Set only when this order buys more time for an existing session.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "extended_session_id", updatable = false)
    private ParkingSession extendedSession;

    @Column(name = "previous_expires_at", updatable = false)
    private Instant previousExpiresAt;

    // When the refund may be requested from the PSP again.
    @Column(name = "refund_after")
    private Instant refundAfter;

    @ElementCollection
    @CollectionTable(name = "parking_order_status_changes", joinColumns = @JoinColumn(name = "order_id"))
    @OrderColumn(name = "position")
    private List<StatusChange> statusChanges = new ArrayList<>();

    protected ParkingOrder() {
    }

    ParkingOrder(ParkingUser owner, ParkingZone zone, Vehicle vehicle, ParkingPriceResponse price) {
        this.paymentReference = UUID.randomUUID();
        this.owner = owner;
        this.zone = zone;
        this.vehicle = vehicle;
        this.durationMinutes = price.durationMinutes();
        this.effectiveDurationMinutes = price.effectiveDurationMinutes();
        this.billableHours = price.billableHours();
        this.hourlyRate = zone.getHourlyRate();
        this.totalPrice = price.totalPrice();
        this.currency = price.currency();
        this.status = Status.PENDING_PAYMENT;
        this.createdAt = Instant.now();
        this.statusChanges.add(new StatusChange(status, createdAt, null));
    }

    ParkingOrder(ParkingSession session, ParkingPriceResponse price) {
        this(session.getOwner(), session.getZone(), session.getVehicle(), price);
        this.extendedSession = session;
        this.previousExpiresAt = session.getExpiresAt();
    }

    Long getId() {
        return id;
    }

    BigDecimal getHourlyRate() {
        return hourlyRate;
    }

    BigDecimal getTotalPrice() {
        return totalPrice;
    }

    String getCurrency() {
        return currency;
    }

    Status getStatus() {
        return status;
    }

    Instant getCreatedAt() {
        return createdAt;
    }

    ParkingUser getOwner() {
        return owner;
    }

    ParkingZone getZone() {
        return zone;
    }

    Vehicle getVehicle() {
        return vehicle;
    }

    int getDurationMinutes() {
        return durationMinutes;
    }

    long getEffectiveDurationMinutes() {
        return effectiveDurationMinutes;
    }

    String getPspTransactionId() {
        return pspTransactionId;
    }

    ParkingSession getExtendedSession() {
        return extendedSession;
    }

    UUID getPaymentReference() {
        return paymentReference;
    }

    void scheduleRefund(Instant next) {
        refundAfter = next;
    }

    void recordRefund(Instant refundedAt) {
        status = Status.REFUNDED;
        statusChanges.add(new StatusChange(status, Instant.now(), refundedAt));
    }

    void recordPaymentResult(Status result, String transactionId, Instant decidedAt) {
        status = result;
        pspTransactionId = transactionId;
        statusChanges.add(new StatusChange(result, Instant.now(), decidedAt));
    }
}
