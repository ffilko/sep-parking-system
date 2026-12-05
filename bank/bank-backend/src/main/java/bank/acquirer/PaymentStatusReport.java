package bank.acquirer;

import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/** What the bank tells the PSP about a payment, both when the PSP asks and when the bank reports a decision. */
record PaymentStatusReport(UUID paymentId, URI paymentUrl, Instant expiresAt, String status, BigDecimal amountRsd,
                           BigDecimal originalAmount, String originalCurrency,
                           UUID pspTransactionId, String stan, UUID globalTransactionId, Instant acquirerTimestamp) {

    static PaymentStatusReport of(AcquirerPayment payment, AcquirerPaymentService.StatusSnapshot snapshot,
                                  URI publicBaseUrl) {
        URI url = UriComponentsBuilder.fromUri(publicBaseUrl)
                .pathSegment("pay", payment.id().toString()).build().toUri();
        var result = snapshot.result();
        return new PaymentStatusReport(payment.id(), url, payment.expiresAt(), snapshot.status(),
                payment.quote().amountRsd(), payment.amount(), payment.currency(),
                payment.pspTransactionId(), payment.stan(),
                result == null ? null : result.globalTransactionId(), result == null ? null : result.decidedAt());
    }
}
