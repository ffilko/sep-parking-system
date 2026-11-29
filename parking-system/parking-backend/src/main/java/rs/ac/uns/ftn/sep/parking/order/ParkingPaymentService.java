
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
		var order = orders.getStatus(ownerId, orderId);

		if (order.status() != ParkingOrder.Status.PENDING_PAYMENT) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "The order is no longer awaiting payment");
		}

		var init = psp.initTransaction(String.valueOf(order.id()), order.totalPrice(), order.currency());
		return new PaymentRedirectResponse(init.paymentUrl());
	}
}
