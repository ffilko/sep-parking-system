package crypto.blockchain;

import crypto.payment.CryptoPayment;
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

import java.math.BigInteger;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "crypto_transactions")
public class CryptoTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private CryptoPayment payment;

    @Column(name = "transaction_hash", nullable = false, updatable = false, length = 66)
    private String transactionHash;

    @Column(name = "chain_id", nullable = false, updatable = false)
    private long chainId;

    @Column(name = "sender_address", length = 42)
    private String senderAddress;

    @Column(name = "recipient_address", length = 42)
    private String recipientAddress;

    @Column(name = "received_amount_wei", precision = 78, scale = 0)
    private BigInteger receivedAmountWei;

    @Column(name = "block_number")
    private Long blockNumber;

    @Column(name = "block_hash", length = 66)
    private String blockHash;

    @Column(name = "confirmations", nullable = false)
    private int confirmations;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private CryptoTransactionStatus status = CryptoTransactionStatus.PENDING;

    @Column(name = "detected_at", nullable = false, updatable = false)
    private Instant detectedAt = Instant.now();

    @Column(name = "block_timestamp")
    private Instant blockTimestamp;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "check_after", nullable = false)
    private Instant checkAfter = Instant.now();

    public void defer(Instant next) {
        checkAfter = next;
    }

    public void record(SepoliaClient.Evidence evidence, CryptoTransactionStatus result) {
        status = result;
        if (evidence == null) return;
        senderAddress = evidence.sender();
        recipientAddress = evidence.recipient();
        receivedAmountWei = evidence.value();
        blockNumber = evidence.blockNumber();
        blockHash = evidence.blockHash();
        blockTimestamp = evidence.timestamp();
        confirmations = evidence.confirmations();
        if (result == CryptoTransactionStatus.CONFIRMED) confirmedAt = Instant.now();
    }

    protected CryptoTransaction() {}

    public CryptoTransaction(CryptoPayment payment, String transactionHash) {
        this.payment = payment;
        this.transactionHash = transactionHash.toLowerCase(Locale.ROOT);
        this.chainId = payment.getChainId();
    }

    public UUID getId() {
        return id;
    }

    public CryptoPayment getPayment() {
        return payment;
    }

    public String getTransactionHash() {
        return transactionHash;
    }

    public long getChainId() {
        return chainId;
    }

    public String getSenderAddress() {
        return senderAddress;
    }

    public String getRecipientAddress() {
        return recipientAddress;
    }

    public BigInteger getReceivedAmountWei() {
        return receivedAmountWei;
    }

    public Long getBlockNumber() {
        return blockNumber;
    }

    public String getBlockHash() {
        return blockHash;
    }

    public int getConfirmations() {
        return confirmations;
    }

    public CryptoTransactionStatus getStatus() {
        return status;
    }

    public Instant getDetectedAt() {
        return detectedAt;
    }

    public Instant getBlockTimestamp() {
        return blockTimestamp;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }
}
