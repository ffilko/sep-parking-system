package psp.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "paypal_payments", uniqueConstraints = @UniqueConstraint(columnNames = "order_id"))
public class PayPalPayment {
	@Id
	@Column(name = "transaction_id")
	private UUID transactionId;

	@Column(name = "order_id", length = 64)
	private String orderId;

	@Column(length = 2048)
	private String approveUrl;

	@Column(length = 64)
	private String captureId;

	@Column(nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(nullable = false, length = 3)
	private String currency;

	@Column(nullable = false, precision = 19, scale = 8)
	private BigDecimal fxRate;

	private Instant pollAfter;

	@Column(nullable = false, updatable = false)
	private Instant createdAt = Instant.now();

	@Version
	private Long version;

	protected PayPalPayment() {}

	public PayPalPayment(UUID transactionId, BigDecimal amount, String currency, BigDecimal fxRate) {
		this.transactionId = transactionId;
		this.amount = amount;
		this.currency = currency;
		this.fxRate = fxRate;
	}

	public UUID getTransactionId() { return transactionId; }
	public String getOrderId() { return orderId; }
	public String getApproveUrl() { return approveUrl; }
	public String getCaptureId() { return captureId; }
	public BigDecimal getAmount() { return amount; }
	public String getCurrency() { return currency; }
	public BigDecimal getFxRate() { return fxRate; }
	public Instant getPollAfter() { return pollAfter; }

	public void attachOrder(String orderId, String approveUrl) {
		this.orderId = orderId;
		this.approveUrl = approveUrl;
	}

	public void recordCapture(String captureId) { this.captureId = captureId; }

	public void schedulePoll(Instant next) { this.pollAfter = next; }
}
