package crypto.payment;

import crypto.merchant.CryptoMerchant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "crypto_payments")
public class CryptoPayment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_id", nullable = false, updatable = false)
    private CryptoMerchant merchant;

    @Column(name = "psp_transaction_id", nullable = false, updatable = false)
    private UUID pspTransactionId;

    @Column(name = "attempt_id", nullable = false, updatable = false, unique = true)
    private UUID attemptId;

    @Column(name = "payment_reference", nullable = false, updatable = false, unique = true)
    private UUID paymentReference = UUID.randomUUID();

    @Column(name = "checkout_token_hash", nullable = false, length = 64, unique = true)
    private String checkoutTokenHash;

    @Column(name = "fiat_amount", nullable = false, updatable = false, precision = 19, scale = 4)
    private BigDecimal fiatAmount;

    @Column(name = "fiat_currency", nullable = false, updatable = false, length = 3)
    private String fiatCurrency;

    @Column(name = "exchange_rate", nullable = false, updatable = false, precision = 38, scale = 18)
    private BigDecimal exchangeRate;

    @Column(name = "exchange_source", nullable = false, updatable = false, length = 32)
    private String exchangeSource;

    @Column(name = "exchange_fetched_at", nullable = false, updatable = false)
    private Instant exchangeFetchedAt;

    @Column(name = "expected_amount_wei", nullable = false, updatable = false, precision = 78, scale = 0)
    private BigInteger expectedAmountWei;

    @Column(name = "crypto_currency", nullable = false, updatable = false, length = 10)
    private String cryptoCurrency = "ETH";

    @Column(name = "recipient_address", nullable = false, updatable = false, length = 42)
    private String recipientAddress;

    @Column(name = "chain_id", nullable = false, updatable = false)
    private long chainId;

    @Column(name = "required_confirmations", nullable = false, updatable = false)
    private int requiredConfirmations;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private CryptoPaymentStatus status = CryptoPaymentStatus.WAITING_FOR_PAYMENT;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected CryptoPayment() {}

    public record Quote(BigDecimal fiatAmount, String fiatCurrency, BigDecimal exchangeRate,
                        String exchangeSource, Instant exchangeFetchedAt, BigInteger expectedAmountWei,
                        Instant expiresAt) {}

    public CryptoPayment(CryptoMerchant merchant, UUID pspTransactionId, UUID attemptId,
                         String checkoutTokenHash, Quote quote, int requiredConfirmations) {
        this.merchant = merchant;
        this.pspTransactionId = pspTransactionId;
        this.attemptId = attemptId;
        this.checkoutTokenHash = checkoutTokenHash;
        this.fiatAmount = quote.fiatAmount();
        this.fiatCurrency = quote.fiatCurrency();
        this.exchangeRate = quote.exchangeRate();
        this.exchangeSource = quote.exchangeSource();
        this.exchangeFetchedAt = quote.exchangeFetchedAt();
        this.expectedAmountWei = quote.expectedAmountWei();
        this.expiresAt = quote.expiresAt();
        this.requiredConfirmations = requiredConfirmations;
        // Keep the destination used for this quote even if the merchant changes wallets.
        this.recipientAddress = merchant.getWalletAddress();
        this.chainId = merchant.getChainId();
    }

    void transition(CryptoPaymentStatus next) {
        status = next;
        if (next == CryptoPaymentStatus.SUCCESS) confirmedAt = Instant.now();
    }

    public String transferData() {
        return "0x" + paymentReference.toString().replace("-", "");
    }

    public UUID getId() {
        return id;
    }

    public CryptoMerchant getMerchant() {
        return merchant;
    }

    public UUID getPspTransactionId() {
        return pspTransactionId;
    }

    public UUID getAttemptId() {
        return attemptId;
    }

    public UUID getPaymentReference() {
        return paymentReference;
    }

    public String getCheckoutTokenHash() {
        return checkoutTokenHash;
    }

    public BigDecimal getFiatAmount() {
        return fiatAmount;
    }

    public String getFiatCurrency() {
        return fiatCurrency;
    }

    public BigDecimal getExchangeRate() {
        return exchangeRate;
    }

    public String getExchangeSource() {
        return exchangeSource;
    }

    public Instant getExchangeFetchedAt() {
        return exchangeFetchedAt;
    }

    public BigInteger getExpectedAmountWei() {
        return expectedAmountWei;
    }

    public String getCryptoCurrency() {
        return cryptoCurrency;
    }

    public String getRecipientAddress() {
        return recipientAddress;
    }

    public long getChainId() {
        return chainId;
    }

    public int getRequiredConfirmations() {
        return requiredConfirmations;
    }

    public CryptoPaymentStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public long getVersion() {
        return version;
    }
}
