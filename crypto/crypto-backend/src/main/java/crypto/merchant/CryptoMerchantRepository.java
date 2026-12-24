package crypto.merchant;

import java.util.Optional;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CryptoMerchantRepository extends JpaRepository<CryptoMerchant, UUID> {
    Optional<CryptoMerchant> findByMerchantId(String merchantId);

    Optional<CryptoMerchant> findByMerchantIdAndActiveTrue(String merchantId);
}
