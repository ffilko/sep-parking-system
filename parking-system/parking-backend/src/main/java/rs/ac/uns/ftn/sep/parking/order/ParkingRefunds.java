package rs.ac.uns.ftn.sep.parking.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import rs.ac.uns.ftn.sep.parking.psp.PspClient;

import java.time.Instant;

/** Asks the PSP to return the money for every REFUND_PENDING order and repeats until the PSP confirms it. */
@Component
class ParkingRefunds {

    private static final Logger log = LoggerFactory.getLogger(ParkingRefunds.class);

    private final ParkingOrderRepository orders;
    private final PspClient psp;
    private final TransactionTemplate transaction;

    ParkingRefunds(ParkingOrderRepository orders, PspClient psp, PlatformTransactionManager manager) {
        this.orders = orders;
        this.psp = psp;
        transaction = new TransactionTemplate(manager);
    }

    @Scheduled(fixedDelayString = "${parking.refund.delay-ms:5000}")
    void requestDueRefunds() {
        for (Long id : orders.findDueRefunds(Instant.now(), Limit.of(20))) {
            try {
                String reference = transaction.execute(status -> claim(id));
                if (reference != null) {
                    Instant refundedAt = psp.refund(reference);
                    transaction.executeWithoutResult(status -> complete(id, refundedAt));
                }
            } catch (RuntimeException exception) {
                log.warn("Refund of order {} will be requested again ({})", id, exception.getMessage());
            }
        }
    }

    // The next attempt is stored first, so a crash or a lost answer only delays the refund.
    private String claim(Long id) {
        ParkingOrder order = orders.findForPaymentUpdate(id).orElseThrow();
        if (order.getStatus() != ParkingOrder.Status.REFUND_PENDING) {
            return null;
        }
        order.scheduleRefund(Instant.now().plusSeconds(30));
        return order.getPaymentReference().toString();
    }

    private void complete(Long id, Instant refundedAt) {
        ParkingOrder order = orders.findForPaymentUpdate(id).orElseThrow();
        if (order.getStatus() == ParkingOrder.Status.REFUND_PENDING) {
            order.recordRefund(refundedAt);
        }
    }
}
