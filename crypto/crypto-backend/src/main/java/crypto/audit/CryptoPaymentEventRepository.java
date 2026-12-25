package crypto.audit;

import java.util.List;

import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CryptoPaymentEventRepository extends JpaRepository<CryptoPaymentEvent, UUID> {
    List<CryptoPaymentEvent> findByPaymentIdOrderByCreatedAtAscIdAsc(UUID paymentId, Pageable page);
}
