package bank.acquirer;

import bank.qr.IpsQrCodec;
import bank.qr.IpsQrPayload;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
class AcquirerPaymentService {

    private final AcquirerPaymentRepository payments;
    private final AcquirerProperties properties;
    private final Clock clock;
    private final ExchangeRates exchangeRates;
    private final IpsQrCodec codec = new IpsQrCodec();

    AcquirerPaymentService(AcquirerPaymentRepository payments, AcquirerProperties properties, Clock clock,
                           ExchangeRates exchangeRates) {
        this.payments = payments;
        this.properties = properties;
        this.clock = clock;
        this.exchangeRates = exchangeRates;
    }

    @Transactional
    public AcquirerPayment create(CreatePaymentRequest request) {
        if (!properties.merchantId().equals(request.merchantId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Unknown bank merchant");
        }
        PaymentMethod method;
        try {
            method = PaymentMethod.valueOf(request.method() == null ? "" : request.method());
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Unsupported payment method");
        }
        Instant timestamp = request.pspTimestamp().truncatedTo(ChronoUnit.MICROS);
        Instant expiresAt = request.expiresAt().truncatedTo(ChronoUnit.MICROS);
        // A replay must see any request already in flight before reporting expiry.
        payments.lockPspRequest(request.pspTransactionId());
        var existing = payments.findByPspTransaction(request.pspTransactionId());
        if (existing.isPresent()) {
            return matching(existing.get(), request, method, timestamp, expiresAt);
        }
        Instant now = clock.instant();
        if (!expiresAt.isAfter(now) || !expiresAt.isAfter(timestamp)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Payment request expired");
        }
        String recipientAccount = request.recipientAccount();
        if (recipientAccount == null || !recipientAccount.matches("[0-9]{18}")
                || !new BigInteger(recipientAccount).mod(BigInteger.valueOf(97)).equals(BigInteger.ONE)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Invalid recipient account");
        }
        var quote = exchangeRates.quote(request.amount(), request.currency());
        String content = method == PaymentMethod.QR ? qrContent(recipientAccount, quote.amountRsd(), now) : null;
        if (!expiresAt.isAfter(clock.instant())) {
            throw new ResponseStatusException(HttpStatus.GONE, "Payment request expired");
        }
        payments.insertIfAbsent(new AcquirerPayment(UUID.randomUUID(), request.pspTransactionId(),
                request.merchantId(), request.stan(), timestamp, request.amount(), request.currency(),
                expiresAt, method, content, quote, recipientAccount));
        return matching(payments.findByPspTransaction(request.pspTransactionId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Bank trace already exists")),
                request, method, timestamp, expiresAt);
    }

    private String qrContent(String recipientAccount, BigDecimal amountRsd, Instant now) {
        LocalDate date = LocalDate.ofInstant(now, ZoneId.of("Europe/Belgrade"));
        int number = payments.nextReferenceNumber(properties.terminalId(), date);

        if (number > 999999) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Daily QR references exhausted");
        }
        String reference = String.format(Locale.ROOT, "%s%02d%03d%06d",
                properties.terminalId(), date.getYear() % 100, date.getDayOfYear(), number);
        return codec.encode(new IpsQrPayload(recipientAccount, properties.recipient(),
                amountRsd, properties.paymentCode(), properties.merchantCategory(),
                reference, "Parking"));
    }

    AcquirerPayment get(UUID id) {
        return payments.find(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment request not found"));
    }

    @Transactional
    public StatusSnapshot status(AcquirerPayment payment) {
        boolean expired = payment.expiredAt(clock.instant());
        if (expired) {
            // A confirmation started before expiry may still be committing.
            payments.lock(payment.id());
        }
        return payments.findResult(payment.id())
                .map(result -> new StatusSnapshot(result.status(), result))
                .orElseGet(() -> new StatusSnapshot(expired ? "EXPIRED" : "PENDING", null));
    }

    record StatusSnapshot(String status, PaymentResult result) {}

    private AcquirerPayment matching(AcquirerPayment payment, CreatePaymentRequest request, PaymentMethod method,
                                      Instant timestamp, Instant expiresAt) {
        if (!payment.merchantId().equals(request.merchantId()) || !payment.stan().equals(request.stan())
                || !payment.pspTimestamp().equals(timestamp) || !payment.expiresAt().equals(expiresAt)
                || payment.amount().compareTo(request.amount()) != 0 || !payment.currency().equals(request.currency())
                || payment.method() != method || !Objects.equals(payment.recipientAccount(), request.recipientAccount())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment request data changed");
        }
        return payment;
    }
}
