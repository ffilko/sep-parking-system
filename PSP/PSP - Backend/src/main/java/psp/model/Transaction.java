package psp.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transactions",
		uniqueConstraints = @UniqueConstraint(columnNames = {"client_id", "merchant_order_id"}))
public class Transaction {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "client_id", nullable = false)
	private Client client;

	@Column(name = "merchant_order_id", nullable = false, length = 100)
	private String merchantOrderId;

	@Column(nullable = false)
	private Instant merchantTimestamp;

	@Column(nullable = false, precision = 19, scale = 4)
	private BigDecimal amount;

	@Column(nullable = false, length = 3)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TransactionStatus status = TransactionStatus.CREATED;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "payment_method_id")
	private PaymentMethod paymentMethod;

	@Column(nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Column(nullable = false)
	private Instant expiresAt;

	@Column(length = 100)
	private String bankMerchantId;

	@Column(length = 18)
	private String bankRecipientAccount;

	@Column(length = 6)
	private String bankStan;

	private Instant bankPspTimestamp;
	private UUID bankPaymentId;

    @Column(unique = true)
    private UUID cryptoReference;

    @Column(length = 66)
    private String cryptoHash;

    @Column(length = 42)
    private String cryptoRecipient;
    @Column(length = 78)
    private String cryptoWei;
    private Integer cryptoRequired;
    private Instant cryptoExpiresAt;
    private Instant cryptoMinedAt;

    public void recordQuote(String recipient, String wei, int required, Instant expiresAt) {
        cryptoRecipient = recipient;
        cryptoWei = wei;
        cryptoRequired = required;
        cryptoExpiresAt = expiresAt;
    }

    public String getCryptoRecipient() { return cryptoRecipient; }
    public String getCryptoWei() { return cryptoWei; }
    public Integer getCryptoRequired() { return cryptoRequired; }
    public Instant getCryptoExpiresAt() { return cryptoExpiresAt; }

    public UUID getCryptoReference() { return cryptoReference; }
    public void setCryptoReference(UUID reference) { cryptoReference = reference; }
    public String getCryptoHash() { return cryptoHash; }
    public void setCryptoHash(String hash) { cryptoHash = hash; }
    public void setCryptoMinedAt(Instant minedAt) { cryptoMinedAt = minedAt; }
	@Column(precision = 14, scale = 2)
	private BigDecimal bankAmountRsd;
	private UUID bankGlobalTransactionId;
	private Instant bankResultAt;
	private Instant bankPollAfter;
	private Instant callbackAfter;
	private Instant callbackDeliveredAt;
	private Instant refundedAt;

	@Column(length = 2048)
	private String bankPaymentUrl;

	@Version
	private long version;

	protected Transaction() {}

	public Transaction(Client client, String merchantOrderId, Instant merchantTimestamp,
	                   BigDecimal amount, String currency, Instant expiresAt) {
		this.client = client;
		this.merchantOrderId = merchantOrderId;
		this.merchantTimestamp = merchantTimestamp;
		this.amount = amount;
		this.currency = currency;
		this.expiresAt = expiresAt;
	}

	public UUID getId() {
		return id;
	}

	public void setId(UUID id) {
		this.id = id;
	}

	public Client getClient() {
		return client;
	}

	public void setClient(Client client) {
		this.client = client;
	}

	public String getMerchantOrderId() {
		return merchantOrderId;
	}

	public void setMerchantOrderId(String merchantOrderId) {
		this.merchantOrderId = merchantOrderId;
	}

	public Instant getMerchantTimestamp() {
		return merchantTimestamp;
	}

	public void setMerchantTimestamp(Instant merchantTimestamp) {
		this.merchantTimestamp = merchantTimestamp;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public void setAmount(BigDecimal amount) {
		this.amount = amount;
	}

	public String getCurrency() {
		return currency;
	}

	public void setCurrency(String currency) {
		this.currency = currency;
	}

	public TransactionStatus getStatus() {
		return status;
	}

	public void setStatus(TransactionStatus status) {
		this.status = status;
	}

	public PaymentMethod getPaymentMethod() {
		return paymentMethod;
	}

	public void setPaymentMethod(PaymentMethod paymentMethod) {
		this.paymentMethod = paymentMethod;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public void setCreatedAt(Instant createdAt) {
		this.createdAt = createdAt;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}

	public void setExpiresAt(Instant expiresAt) {
		this.expiresAt = expiresAt;
	}

	public long getVersion() {
		return version;
	}

	public String getBankMerchantId() { return bankMerchantId; }

	public String getBankRecipientAccount() { return bankRecipientAccount; }

	public String getBankStan() { return bankStan; }

	public Instant getBankPspTimestamp() { return bankPspTimestamp; }

	public UUID getBankPaymentId() { return bankPaymentId; }
	public BigDecimal getBankAmountRsd() {
		return bankAmountRsd == null && "RSD".equals(currency) ? amount : bankAmountRsd;
	}

	public String getBankPaymentUrl() { return bankPaymentUrl; }
	public Instant getBankPollAfter() { return bankPollAfter; }
	public Instant getCallbackAfter() { return callbackAfter; }
	public Instant getCallbackDeliveredAt() { return callbackDeliveredAt; }

	/** When the bank or the blockchain decided the payment, not when the PSP heard about it. */
	public Instant getDecidedAt() { return cryptoMinedAt != null ? cryptoMinedAt : bankResultAt; }

	public Instant getRefundedAt() { return refundedAt; }
	public void recordRefund(Instant at) { refundedAt = at; }

	public void scheduleBankPoll(Instant next) { bankPollAfter = next; }

	public void recordBankResult(TransactionStatus result, UUID bankResultId, Instant bankDecision, Instant now) {
		status = result;
		bankGlobalTransactionId = bankResultId;
		bankResultAt = bankDecision;
		callbackAfter = now;
	}

	public void scheduleCallback(Instant next) { callbackAfter = next; }

	public void completeCallback(Instant deliveredAt) { callbackDeliveredAt = deliveredAt; }

	public void startBankPayment(String merchantId, String stan, Instant timestamp, String recipientAccount) {
		bankMerchantId = merchantId;
		bankRecipientAccount = recipientAccount;
		bankStan = stan;
		bankPspTimestamp = timestamp;
	}

	public void attachBankPayment(UUID paymentId, String paymentUrl, BigDecimal amountRsd) {
		bankPaymentId = paymentId;
		bankPaymentUrl = paymentUrl;
		bankAmountRsd = amountRsd;
	}

	public void setVersion(long version) {
		this.version = version;
	}
}
