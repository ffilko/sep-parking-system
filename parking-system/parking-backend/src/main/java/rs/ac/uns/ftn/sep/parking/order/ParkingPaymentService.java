
package rs.ac.uns.ftn.sep.parking.order;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import rs.ac.uns.ftn.sep.parking.psp.PspClient;

@Service
public class ParkingPaymentService {

	public record PaymentRedirectResponse(String paymentUrl) {}

	private final ParkingOrderService orders;
	private final PspClient psp;

	public ParkingPaymentService(ParkingOrderService orders, PspClient psp) {
		this.orders = orders;
		this.psp = psp;
	}

	public PaymentRedirectResponse start(long ownerId, Long orderId) {
		var order = orders.requireOwnedStatus(ownerId, orderId);

		if (order.getStatus() != ParkingOrder.Status.PENDING_PAYMENT) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "The order is no longer awaiting payment");
		}

		String reference = order.getPaymentReference() == null
				? order.getId().toString() : order.getPaymentReference().toString();
		var init = psp.initTransaction(reference, order.getTotalPrice(), order.getCurrency());
		return new PaymentRedirectResponse(init.paymentUrl());
	}
}
