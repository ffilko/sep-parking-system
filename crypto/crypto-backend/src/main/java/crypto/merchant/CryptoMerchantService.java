package crypto.merchant;

import crypto.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CryptoMerchantService {

    private final CryptoMerchantRepository merchants;

    public CryptoMerchantService(CryptoMerchantRepository merchants) {
        this.merchants = merchants;
    }

    @Transactional(readOnly = true)
    public CryptoMerchant requireActive(String merchantId) {
        if (merchantId == null || merchantId.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Merchant ID is required");
        }
        return merchants.findByMerchantIdAndActiveTrue(merchantId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Active crypto merchant not found"));
    }
}
