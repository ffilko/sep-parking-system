package crypto.merchant;

import crypto.config.CryptoProperties;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CryptoMerchantInitializer implements ApplicationRunner {

    private static final String PARKING_ID = "PARKING_SERVICE";

    private final CryptoMerchantRepository merchants;
    private final CryptoProperties properties;

    public CryptoMerchantInitializer(CryptoMerchantRepository merchants, CryptoProperties properties) {
        this.merchants = merchants;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        String wallet = properties.merchantWallet();
        if (wallet == null || wallet.isBlank()) {
            return;
        }

        long chainId = properties.ethereum().chainId();
        var existing = merchants.findByMerchantId(PARKING_ID);
        if (existing.isEmpty()) {
            merchants.save(new CryptoMerchant(PARKING_ID, "Parking Service", wallet, chainId));
            return;
        }

        var parking = existing.get();
        if (parking.getChainId() != chainId || !parking.getWalletAddress().equalsIgnoreCase(wallet)) {
            throw new IllegalStateException("PARKING_SERVICE wallet or network differs from crypto_merchants. "
                    + "Check CRYPTO_MERCHANT_WALLET and the configured network before restarting.");
        }
    }
}
