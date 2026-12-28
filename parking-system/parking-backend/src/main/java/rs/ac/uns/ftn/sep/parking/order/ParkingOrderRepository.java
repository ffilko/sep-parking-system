package rs.ac.uns.ftn.sep.parking.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import rs.ac.uns.ftn.sep.parking.vehicle.Vehicle;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParkingOrderRepository extends JpaRepository<ParkingOrder, Long> {

    String STATUS_QUERY = """
            select o.id as id, o.paymentReference as paymentReference, o.status as status, z.id as zoneId, z.name as zoneName,
                   v.id as vehicleId, v.registrationPlate as registrationPlate,
                   o.durationMinutes as durationMinutes, o.effectiveDurationMinutes as effectiveDurationMinutes,
                   o.billableHours as billableHours, o.totalPrice as totalPrice,
                   o.currency as currency, o.createdAt as createdAt, o.previousExpiresAt as previousExpiresAt,
                   s.id as sessionId, s.startsAt as startsAt, s.expiresAt as expiresAt,
                   z.minDurationMinutes as minDurationMinutes, z.maxDurationMinutes as maxDurationMinutes,
                   z.maxExtensions as maxExtensions,
                   (select count(e.id) from ParkingOrder e where e.extendedSession = s
                       and e.status = PAID) as paidExtensions,
                   (select max(e.id) from ParkingOrder e where e.extendedSession = s
                       and e.status = PENDING_PAYMENT) as openExtensionOrderId
            from ParkingOrder o
            join o.zone z
            join o.vehicle v
            left join ParkingSession s on s.order = o or s = o.extendedSession
            """;

    @Query(STATUS_QUERY + "where o.owner.id = :ownerId order by o.createdAt desc, o.id desc")
    List<OrderStatus> findStatusesByOwner(@Param("ownerId") long ownerId);

    @Query(STATUS_QUERY + """
            where o.owner.id = :ownerId and s.order = o and s.expiresAt > :now and s.expiresAt <= :until
            order by s.expiresAt, s.id
            """)
    List<OrderStatus> findExpiring(@Param("ownerId") long ownerId, @Param("now") Instant now,
                                   @Param("until") Instant until);

    @Query(STATUS_QUERY + "where o.id = :orderId and o.owner.id = :ownerId")
    Optional<OrderStatus> findStatusByIdAndOwner(@Param("orderId") Long orderId, @Param("ownerId") long ownerId);

    interface OrderStatus {
        Long getId();
        UUID getPaymentReference();
        ParkingOrder.Status getStatus();
        Long getZoneId();
        String getZoneName();
        Long getVehicleId();
        String getRegistrationPlate();
        int getDurationMinutes();
        long getEffectiveDurationMinutes();
        int getBillableHours();
        BigDecimal getTotalPrice();
        String getCurrency();
        Instant getCreatedAt();
        Instant getPreviousExpiresAt();
        Long getSessionId();
        Instant getStartsAt();
        Instant getExpiresAt();
        int getMinDurationMinutes();
        int getMaxDurationMinutes();
        int getMaxExtensions();
        long getPaidExtensions();
        Long getOpenExtensionOrderId();
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ParkingOrder o where o.id = :orderId")
    Optional<ParkingOrder> findForPaymentUpdate(@Param("orderId") Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ParkingOrder> findByPaymentReference(UUID paymentReference);

    @Query("""
            select o.id from ParkingOrder o where o.status = REFUND_PENDING
            and (o.refundAfter is null or o.refundAfter <= :now) order by o.refundAfter nulls first, o.id
            """)
    List<Long> findDueRefunds(@Param("now") Instant now, Limit limit);

    Optional<ParkingOrder> findByExtendedSession_IdAndStatus(Long sessionId, ParkingOrder.Status status);

    int countByExtendedSession_IdAndStatus(Long sessionId, ParkingOrder.Status status);

    @Query("select o.id from ParkingOrder o where o.paymentReference = :reference and o.owner.id = :ownerId")
    Optional<Long> findOwnedIdByReference(@Param("reference") UUID reference, @Param("ownerId") long ownerId);

    @Query("select v from Vehicle v where v.id = :vehicleId and v.owner.id = :ownerId")
    Optional<Vehicle> findOwnedVehicle(@Param("vehicleId") Long vehicleId, @Param("ownerId") Long ownerId);
}
