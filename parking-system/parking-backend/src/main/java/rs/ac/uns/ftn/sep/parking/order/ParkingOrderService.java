package rs.ac.uns.ftn.sep.parking.order;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import rs.ac.uns.ftn.sep.parking.auth.ParkingUser;
import rs.ac.uns.ftn.sep.parking.auth.ParkingUserRepository;
import rs.ac.uns.ftn.sep.parking.vehicle.Vehicle;
import rs.ac.uns.ftn.sep.parking.zone.ParkingPriceResponse;
import rs.ac.uns.ftn.sep.parking.zone.ParkingPriceService;
import rs.ac.uns.ftn.sep.parking.zone.ParkingZone;
import rs.ac.uns.ftn.sep.parking.zone.ParkingZoneRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ParkingOrderService {

    private static final Duration EXPIRY_NOTICE = Duration.ofMinutes(5);

    private final ParkingOrderRepository orders;
    private final ParkingUserRepository users;
    private final ParkingZoneRepository zones;
    private final ParkingPriceService prices;

    public ParkingOrderService(ParkingOrderRepository orders, ParkingUserRepository users,
                               ParkingZoneRepository zones, ParkingPriceService prices) {
        this.orders = orders;
        this.users = users;
        this.zones = zones;
        this.prices = prices;
    }

    @Transactional(readOnly = true)
    public List<ParkingOrderStatusResponse> list(long ownerId) {
        return orders.findStatusesByOwner(ownerId).stream().map(this::statusResponse).toList();
    }

    /** Sessions to warn about. Read from the current expiry, so an extension also moves the notice. */
    @Transactional(readOnly = true)
    public List<ParkingOrderStatusResponse> listExpiring(long ownerId) {
        Instant now = Instant.now();
        return orders.findExpiring(ownerId, now, now.plus(EXPIRY_NOTICE)).stream().map(this::statusResponse).toList();
    }

    @Transactional(readOnly = true)
    public ParkingOrderStatusResponse getStatus(long ownerId, Long orderId) {
        return statusResponse(requireOwnedStatus(ownerId, orderId));
    }

    @Transactional(readOnly = true)
    public ParkingOrderStatusResponse getStatusByReference(long ownerId, UUID reference) {
        Long id = orders.findOwnedIdByReference(reference, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Parking order not found"));
        return statusResponse(requireOwnedStatus(ownerId, id));
    }

    ParkingOrderRepository.OrderStatus requireOwnedStatus(long ownerId, Long orderId) {
        return orders.findStatusByIdAndOwner(orderId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Parking order not found"));
    }

    private ParkingOrderStatusResponse statusResponse(ParkingOrderRepository.OrderStatus order) {
        var session = order.getStatus() == ParkingOrder.Status.PAID
                ? new ParkingOrderStatusResponse.Session(order.getSessionId(), order.getStartsAt(), order.getExpiresAt(),
                        ParkingExtensionService.allowedMinutes(order.getStartsAt(), order.getExpiresAt(),
                                order.getMinDurationMinutes(), order.getMaxDurationMinutes(),
                                order.getMaxExtensions(), order.getPaidExtensions()),
                        order.getOpenExtensionOrderId())
                : null;
        return new ParkingOrderStatusResponse(order.getId(), order.getStatus(), order.getZoneId(),
                order.getZoneName(), order.getVehicleId(), order.getRegistrationPlate(), order.getDurationMinutes(),
                order.getEffectiveDurationMinutes(), order.getBillableHours(),
                order.getTotalPrice(), order.getCurrency(), order.getCreatedAt(),
                order.getPreviousExpiresAt(), session);
    }

    @Transactional
    public ParkingOrderResponse create(long ownerId, Long zoneId, Long vehicleId, int durationMinutes) {
        ParkingUser owner = users.findById(ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        ParkingPriceResponse price = prices.calculatePrice(zoneId, durationMinutes);
        // The price service loaded this zone in the same persistence context.
        ParkingZone zone = zones.getReferenceById(price.zoneId());
        Vehicle vehicle = orders.findOwnedVehicle(vehicleId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vehicle not found"));

        ParkingOrder order = orders.save(new ParkingOrder(owner, zone, vehicle, price));
        return new ParkingOrderResponse(order.getId(), price.zoneId(), vehicleId, price.durationMinutes(),
                order.getEffectiveDurationMinutes(), price.billableHours(), order.getHourlyRate(), order.getTotalPrice(), order.getCurrency(),
                order.getStatus(), order.getCreatedAt());
    }
}
