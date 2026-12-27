package rs.ac.uns.ftn.sep.parking.order;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import rs.ac.uns.ftn.sep.parking.zone.ParkingPriceResponse;
import rs.ac.uns.ftn.sep.parking.zone.ParkingPriceService;
import rs.ac.uns.ftn.sep.parking.zone.ParkingZone;

import java.time.Duration;
import java.time.Instant;

/** Creates the order that buys more time for an active session; the payment callback applies it. */
@Service
public class ParkingExtensionService {

    private final ParkingSessionRepository sessions;
    private final ParkingOrderRepository orders;
    private final ParkingOrderService orderService;
    private final ParkingPriceService prices;

    public ParkingExtensionService(ParkingSessionRepository sessions, ParkingOrderRepository orders,
                                   ParkingOrderService orderService, ParkingPriceService prices) {
        this.sessions = sessions;
        this.orders = orders;
        this.orderService = orderService;
        this.prices = prices;
    }

    @Transactional
    public ParkingOrderStatusResponse request(long ownerId, Long sessionId, int durationMinutes) {
        // Parallel requests for one session wait here, so the second one sees the order of the first.
        ParkingSession session = sessions.findOwnedForExtension(sessionId, ownerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Parking session not found"));
        if (!Instant.now().isBefore(session.getExpiresAt())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The parking session has expired");
        }

        ParkingOrder open = orders.findByExtendedSession_IdAndStatus(sessionId, ParkingOrder.Status.PENDING_PAYMENT)
                .orElse(null);
        if (open != null) {
            if (open.getDurationMinutes() != durationMinutes) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Another extension is awaiting payment");
            }
            return orderService.getStatus(ownerId, open.getId());
        }

        ParkingZone zone = session.getZone();
        if (orders.countByExtendedSession_IdAndStatus(sessionId, ParkingOrder.Status.PAID) >= zone.getMaxExtensions()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The zone does not allow another extension");
        }
        ParkingPriceResponse price = prices.calculatePrice(zone.getId(), durationMinutes);
        long paidMinutes = Duration.between(session.getStartsAt(), session.getExpiresAt()).toMinutes();
        if (paidMinutes + price.effectiveDurationMinutes() > zone.getMaxDurationMinutes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At most "
                    + Math.max(0, zone.getMaxDurationMinutes() - paidMinutes) + " more minutes can be bought");
        }

        ParkingOrder order = orders.save(new ParkingOrder(session, price));
        return orderService.getStatus(ownerId, order.getId());
    }
}
