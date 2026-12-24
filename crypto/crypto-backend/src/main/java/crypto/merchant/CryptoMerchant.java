package crypto.merchant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "crypto_merchants")
public class CryptoMerchant {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "merchant_id", nullable = false, updatable = false, length = 100, unique = true)
    private String merchantId;

    @Column(name = "name", nullable = false, updatable = false, length = 150)
    private String name;

    @Column(name = "wallet_address", nullable = false, updatable = false, length = 42)
    private String walletAddress;

    @Column(name = "chain_id", nullable = false, updatable = false)
    private long chainId;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected CryptoMerchant() {}

    public CryptoMerchant(String merchantId, String name, String walletAddress, long chainId) {
        this.merchantId = merchantId;
        this.name = name;
        this.walletAddress = walletAddress;
        this.chainId = chainId;
    }

    public UUID getId() {
        return id;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public String getName() {
        return name;
    }

    public String getWalletAddress() {
        return walletAddress;
    }

    public long getChainId() {
        return chainId;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
