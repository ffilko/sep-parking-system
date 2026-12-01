package bank.acquirer;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
class CardPayments {

    private final AcquirerPaymentRepository payments;
    private final PaymentCards cards;
    private final FundsReservation funds;
    private final Clock clock;

    CardPayments(AcquirerPaymentRepository payments, PaymentCards cards, FundsReservation funds, Clock clock) {
        this.payments = payments;
        this.cards = cards;
        this.funds = funds;
        this.clock = clock;
    }

    // One attempt per payment: the first well formed submission decides, later ones get that decision.
    @Transactional
    public QrPaymentResult authorize(UUID paymentId, CardForm form) {
        // A card payment is one without QR content.
        var payment = payments.lock(paymentId).filter(found -> found.qrContent() == null).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Card payment not found"));
        var previous = payments.findResult(paymentId);
        if (previous.isPresent()) {
            return previous.get();
        }
        Instant now = clock.instant();
        if (payment.expiredAt(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Payment request expired");
        }
        if (!form.errors(now).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid card data");
        }
        UUID account = cards.account(form.pan(), form.expiry(), form.securityCode()).orElse(null);
        return funds.reserve(payment, account, payment.quote().amountRsd());
    }
}
