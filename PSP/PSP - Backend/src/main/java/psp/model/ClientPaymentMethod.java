package psp.model;

import jakarta.persistence.*;
import jakarta.persistence.UniqueConstraint;

import java.util.UUID;

@Entity
@Table(name = "client_payment_methods",
		uniqueConstraints = @UniqueConstraint(columnNames = {"client_id", "payment_method_id"}))
public class ClientPaymentMethod {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "client_id", nullable = false)
	private Client client;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "payment_method_id", nullable = false)
	private PaymentMethod paymentMethod;

	@Column(nullable = false)
	private boolean active = true;

	@Column(columnDefinition = "TEXT")
	private String configEncrypted;

	@Version
	private long version;

	protected ClientPaymentMethod() {}

	public ClientPaymentMethod(Client client, PaymentMethod paymentMethod, String configEncrypted) {
		this.client = client;
		this.paymentMethod = paymentMethod;
		this.configEncrypted = configEncrypted;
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

	public PaymentMethod getPaymentMethod() {
		return paymentMethod;
	}

	public void setPaymentMethod(PaymentMethod paymentMethod) {
		this.paymentMethod = paymentMethod;
	}

	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public String getConfigEncrypted() {
		return configEncrypted;
	}

	public void setConfigEncrypted(String configEncrypted) {
		this.configEncrypted = configEncrypted;
	}

	public long getVersion() {
		return version;
	}

	public void setVersion(long version) {
		this.version = version;
	}
}
