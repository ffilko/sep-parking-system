package rs.ac.uns.ftn.sep.parking.order;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceUnitUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import rs.ac.uns.ftn.sep.parking.order.PaymentCallbackController.PaymentCallbackRequest;
import rs.ac.uns.ftn.sep.parking.order.PaymentCallbackController.PaymentCallbackResponse;
import rs.ac.uns.ftn.sep.parking.order.PaymentCallbackController.PaymentStatus;
import rs.ac.uns.ftn.sep.parking.order.PaymentCallbackController.SessionResponse;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class PaymentCallbackService {

    private final ParkingOrderRepository orders;
    private final ParkingSessionRepository sessions;
    private final PersistenceUnitUtil persistence;

    public PaymentCallbackService(ParkingOrderRepository orders, ParkingSessionRepository sessions,
                                  EntityManagerFactory entityManagerFactory) {
        this.orders = orders;
        this.sessions = sessions;
        this.persistence = entityManagerFactory.getPersistenceUnitUtil();
    }

    @Transactional
    public PaymentCallbackResponse confirm(PaymentCallbackRequest request) {
        if ((request.orderId() == null) == (request.merchantOrderReference() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide exactly one parking order identifier");
        }
        ParkingOrder order = (request.merchantOrderReference() == null
                ? orders.findForPaymentUpdate(request.orderId()) : orders.findByPaymentReference(request.merchantOrderReference()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Parking order not found"));

        if (order.getTotalPrice().compareTo(request.paidAmount()) != 0 || !order.getCurrency().equals(request.currency())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount or currency does not match the order");
        }

        boolean paid = request.status() == PaymentStatus.SUCCESS;

        if (order.getStatus() != ParkingOrder.Status.PENDING_PAYMENT) {
            if (paid == (order.getStatus() == ParkingOrder.Status.PAYMENT_FAILED)
                    || !request.pspTransactionId().equals(order.getPspTransactionId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Conflicting result for a finalized order");
            }
            ParkingSession existing = order.getStatus() != ParkingOrder.Status.PAID ? null
                    : order.getExtendedSession() != null ? order.getExtendedSession()
                    : sessions.findByOrder_Id(order.getId()).orElseThrow();
            return response(order, existing);
        }

        if (!paid) {
            order.recordPaymentResult(ParkingOrder.Status.PAYMENT_FAILED, request.pspTransactionId(), request.decidedAt());
            return response(order, null);
        }
        if (order.getExtendedSession() == null) {
            order.recordPaymentResult(ParkingOrder.Status.PAID, request.pspTransactionId(), request.decidedAt());
            return response(order, sessions.save(new ParkingSession(order, Instant.now().truncatedTo(ChronoUnit.MICROS))));
        }

        ParkingSession session = sessions.findForExtension(order.getExtendedSession().getId()).orElseThrow();
        if (!canStillExtend(session, order, request.decidedAt())) {
            order.recordPaymentResult(ParkingOrder.Status.REFUND_PENDING, request.pspTransactionId(), request.decidedAt());
            return response(order, null);
        }
        order.recordPaymentResult(ParkingOrder.Status.PAID, request.pspTransactionId(), request.decidedAt());
        session.extend(order.getEffectiveDurationMinutes());
        return response(order, session);
    }

    // The payment time decides, so a late callback does not take away time that was paid for before the expiry.
    private boolean canStillExtend(ParkingSession session, ParkingOrder order, Instant decidedAt) {
        Instant now = Instant.now();
        Instant oldExpiry = session.getExpiresAt();
        Instant newExpiry = oldExpiry.plus(order.getEffectiveDurationMinutes(), ChronoUnit.MINUTES);
        return (decidedAt == null ? now : decidedAt).isBefore(oldExpiry)
                && now.isBefore(newExpiry)
                && !sessions.existsByVehicleAndStartsAtGreaterThanEqual(session.getVehicle(), oldExpiry);
    }

    private PaymentCallbackResponse response(ParkingOrder order, ParkingSession session) {
        SessionResponse details = session == null ? null : new SessionResponse(
                session.getId(),
                (Long) persistence.getIdentifier(order.getOwner()),
                order.getZone().getId(),
                (Long) persistence.getIdentifier(order.getVehicle()),
                session.getStartsAt(), session.getExpiresAt(), session.getPaidAmount(),
                session.getCurrency(), session.getPspTransactionId());
        return new PaymentCallbackResponse(order.getId(), order.getStatus(), details);
    }
}
