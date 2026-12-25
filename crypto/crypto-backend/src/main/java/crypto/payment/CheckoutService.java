package crypto.payment;

import crypto.audit.CryptoPaymentEvent;
import crypto.audit.CryptoPaymentEventRepository;
import crypto.blockchain.CryptoTransaction;
import crypto.blockchain.CryptoTransactionRepository;
import crypto.common.ApiException;
import crypto.config.CryptoProperties;
import crypto.exchange.QuoteService;
import crypto.merchant.CryptoMerchantService;
import crypto.outbox.OutboxEvent;
import crypto.outbox.OutboxEventRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashSet;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static crypto.payment.CheckoutController.*;
import static crypto.payment.CryptoPaymentStatus.*;
import static java.nio.charset.StandardCharsets.UTF_8;

@Service
public class CheckoutService {
    private final CryptoPaymentRepository payments;
    private final CryptoTransactionRepository transfers;
    private final CryptoPaymentEventRepository history;
    private final OutboxEventRepository outbox;
    private final CryptoMerchantService merchants;
    private final QuoteService quotes;
    private final CryptoProperties config;
    private final ObjectMapper json;
    private final URI returnBase;

    public CheckoutService(CryptoPaymentRepository payments, CryptoTransactionRepository transfers,
                           CryptoPaymentEventRepository history, OutboxEventRepository outbox,
                           CryptoMerchantService merchants, QuoteService quotes, CryptoProperties config,
                           ObjectMapper json, @Value("${crypto.return-base:https://127.0.0.1:5174}") URI returnBase) {
        this.payments = payments;
        this.transfers = transfers;
        this.history = history;
        this.outbox = outbox;
        this.merchants = merchants;
        this.quotes = quotes;
        this.config = config;
        this.json = json;
        this.returnBase = returnBase;
    }

    // One attempt per PSP transaction. Retries recover the same link without storing the bearer token.
    private String token(UUID id) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(config.psp().sharedSecret().getBytes(UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("checkout:" + id).getBytes(UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    // MetaMask rejects calldata for transfers between accounts in the same wallet.
    // Keep the quoted amount unique per recipient. Never increase the customer's price.
    public static CryptoPayment.Quote allocate(CryptoPayment.Quote quote, CryptoPaymentRepository payments,
                                        long chain, String recipient) {
        var maximum = quote.expectedAmountWei();
        var minimum = maximum.subtract(BigInteger.valueOf(999)).max(BigInteger.ONE);
        var used = new HashSet<>(payments.reservedAmounts(chain, recipient, minimum, maximum));
        var wei = maximum;
        while (used.contains(wei)) wei = wei.subtract(BigInteger.ONE);
        if (wei.compareTo(minimum) < 0) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Please request a fresh quote");
        }
        return new CryptoPayment.Quote(quote.fiatAmount(), quote.fiatCurrency(), quote.exchangeRate(),
                quote.exchangeSource(), quote.exchangeFetchedAt(), wei, quote.expiresAt());
    }

    @Transactional
    public Redirect start(Start request) {
        var merchant = merchants.requireActive(request.merchantId());
        String token = token(request.transactionId());
        String hash = digest(token);
        var payment = payments.findByAttemptId(request.transactionId()).orElseGet(() -> {
            var base = quotes.quote(request.amount(), request.expiresAt());
            payments.lockQuotes(merchant.getChainId());
            var existing = payments.findByAttemptId(request.transactionId());
            if (existing.isPresent()) return existing.get();
            var quote = allocate(base, payments, merchant.getChainId(), merchant.getWalletAddress());
            var created = payments.save(new CryptoPayment(merchant, request.transactionId(),
                    request.transactionId(), hash, quote, config.ethereum().minConfirmations()));
            history.save(new CryptoPaymentEvent(created, "PAYMENT_CREATED", null, null));
            return created;
        });
        if (!merchant.getId().equals(payment.getMerchant().getId()) || !hash.equals(payment.getCheckoutTokenHash())
                || payment.getFiatAmount().compareTo(request.amount()) != 0
                || payment.getExpiresAt().isAfter(request.expiresAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "Payment request differs from the original");
        }
        return new Redirect(payment.getPaymentReference(), token, payment.getExpiresAt(),
                payment.getRecipientAddress(), payment.getExpectedAmountWei().toString(), payment.getRequiredConfirmations());
    }

    @Transactional(readOnly = true)
    public Proof proof(UUID reference) {
        var payment = payments.findByPaymentReference(reference)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Unknown payment"));
        var transfer = transfers.findByPaymentIdOrderByDetectedAtAscIdAsc(payment.getId()).stream()
                .filter(t -> t.getStatus() == crypto.blockchain.CryptoTransactionStatus.CONFIRMED)
                .findFirst().orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "No confirmed transfer"));
        return new Proof(payment.getPspTransactionId(), reference, payment.getStatus(), transfer.getTransactionHash(),
                transfer.getRecipientAddress(), transfer.getReceivedAmountWei().toString(), transfer.getConfirmations(),
                transfer.getChainId(), transfer.getBlockTimestamp());
    }

    @Transactional
    public View checkout(String token, String hash, boolean cancel) {
        var payment = payments.findLockedByCheckoutTokenHash(digest(token))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Checkout not found"));
        var transfer = transfers.findByPaymentIdOrderByDetectedAtAscIdAsc(payment.getId())
                .stream().findFirst().orElse(null);
        if (hash != null && transfer == null) {
            if (payment.getStatus() != WAITING_FOR_PAYMENT && payment.getStatus() != EXPIRED) {
                throw new ApiException(HttpStatus.CONFLICT, "Payment closed");
            }
            if (transfers.findByChainIdAndTransactionHash(payment.getChainId(), hash).isPresent()) {
                throw new ApiException(HttpStatus.CONFLICT, "Transaction already registered");
            }
            transfer = transfers.save(new CryptoTransaction(payment, hash));
            if (payment.getStatus() == WAITING_FOR_PAYMENT) change(payment, SUBMITTED, hash);
        } else if (hash != null && !hash.equalsIgnoreCase(transfer.getTransactionHash())) {
            throw new ApiException(HttpStatus.CONFLICT, "A transaction was already submitted");
        } else if (payment.getStatus() == WAITING_FOR_PAYMENT) {
            if (!Instant.now().isBefore(payment.getExpiresAt())) change(payment, EXPIRED, null);
            else if (cancel) change(payment, CANCELLED, null);
        }
        return new View(payment.getFiatAmount().stripTrailingZeros().toPlainString(),
                payment.getExchangeRate().stripTrailingZeros().toPlainString(), payment.getExpectedAmountWei().toString(),
                payment.getRecipientAddress(), payment.getChainId(), payment.transferData(), payment.getExpiresAt(),
                payment.getStatus(), transfer == null ? null : transfer.getTransactionHash(),
                transfer == null ? 0 : transfer.getConfirmations(), payment.getRequiredConfirmations(),
                returnBase.resolve("/api/public/payments/" + payment.getPspTransactionId() + "/parking-return").toString());
    }

    record Result(UUID transactionId, UUID reference, BigDecimal amount, String currency,
                  CryptoPaymentStatus status, String hash) {}

    void change(CryptoPayment payment, CryptoPaymentStatus next, String hash) {
        var previous = payment.getStatus();
        if (previous == next) return;
        payment.transition(next);
        history.save(new CryptoPaymentEvent(payment, "PAYMENT_" + next, previous, null));
        if (next == SUBMITTED || next == CONFIRMING || previous == EXPIRED) return;
        var result = new Result(payment.getPspTransactionId(), payment.getPaymentReference(),
                payment.getFiatAmount(), payment.getFiatCurrency(), next, hash);
        outbox.save(new OutboxEvent(payment, "PAYMENT_RESULT", json.writeValueAsString(result)));
    }
}
