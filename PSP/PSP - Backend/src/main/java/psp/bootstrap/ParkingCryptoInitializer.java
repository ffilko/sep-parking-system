package psp.bootstrap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import psp.model.ClientPaymentMethod;
import psp.repository.ClientPaymentMethodRepository;
import psp.repository.ClientRepository;
import psp.repository.PaymentMethodRepository;

@Component
@ConditionalOnProperty(name = "psp.crypto.initialize-parking", havingValue = "true")
public class ParkingCryptoInitializer {
    private final ClientRepository clients;
    private final ClientPaymentMethodRepository subscriptions;
    private final PaymentMethodRepository methods;
    private final String merchantId;

    public ParkingCryptoInitializer(ClientRepository clients, ClientPaymentMethodRepository subscriptions,
                                    PaymentMethodRepository methods,
                                    @Value("${psp.crypto.merchant-id:${psp.acquirer.psp-merchant-id:}}") String merchantId) {
        this.clients = clients;
        this.subscriptions = subscriptions;
        this.methods = methods;
        this.merchantId = merchantId;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void subscribeIfMissing() {
        clients.findByMerchantId(merchantId).flatMap(c -> clients.findByIdForUpdate(c.getId())).ifPresent(client -> {
            if (client.isActive() && subscriptions.findByClientIdAndPaymentMethodCode(client.getId(), "CRYPTO").isEmpty()) {
                methods.findByCode("CRYPTO").filter(method -> method.isActive())
                        .ifPresent(method -> subscriptions.save(new ClientPaymentMethod(client, method, null)));
            }
        });
    }
}
