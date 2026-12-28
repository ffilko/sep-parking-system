package rs.ac.uns.ftn.sep.parking.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ParkingOrderStatusResponse(
        Long id,
        ParkingOrder.Status status,
        Long zoneId,
        String zoneName,
        Long vehicleId,
        String registrationPlate,
        int durationMinutes,
        long effectiveDurationMinutes,
        int billableHours,
        BigDecimal totalPrice,
        String currency,
        Instant createdAt,
        Instant previousExpiresAt,
        Session session
) {
    public record Session(Long id, Instant startsAt, Instant expiresAt,
                          List<Integer> extensionMinutes, Long openExtensionOrderId) {
    }
}
