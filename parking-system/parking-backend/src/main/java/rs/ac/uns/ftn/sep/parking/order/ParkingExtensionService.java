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
import java.util.List;
import java.util.stream.IntStream;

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
        List<Integer> allowed = allowedMinutes(session.getStartsAt(), session.getExpiresAt(),
                zone.getMinDurationMinutes(), zone.getMaxDurationMinutes(), zone.getMaxExtensions(),
                orders.countByExtendedSession_IdAndStatus(sessionId, ParkingOrder.Status.PAID));
        if (allowed.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The zone does not allow another extension");
        }
        ParkingPriceResponse price = prices.calculatePrice(zone.getId(), durationMinutes);
        if (price.effectiveDurationMinutes() > allowed.getLast()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "At most " + allowed.getLast() + " more minutes can be bought");
        }

        ParkingOrder order = orders.save(new ParkingOrder(session, price));
        return orderService.getStatus(ownerId, order.getId());
    }

    /** Whole hours that can still be bought; empty when the zone allows no further extension. */
    static List<Integer> allowedMinutes(Instant startsAt, Instant expiresAt, int minMinutes, int maxMinutes,
                                        int maxExtensions, long paidExtensions) {
        if (paidExtensions >= maxExtensions) {
            return List.of();
        }
        long available = maxMinutes - Duration.between(startsAt, expiresAt).toMinutes();
        int shortest = Math.max(1, Math.ceilDiv(minMinutes, 60)) * 60;
        return IntStream.iterate(shortest, minutes -> minutes <= available, minutes -> minutes + 60).boxed().toList();
    }
}
