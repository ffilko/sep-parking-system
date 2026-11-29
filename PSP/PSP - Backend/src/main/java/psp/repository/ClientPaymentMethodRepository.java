package psp.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import psp.model.ClientPaymentMethod;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ClientPaymentMethodRepository extends JpaRepository<ClientPaymentMethod, UUID> {
	List<ClientPaymentMethod> findByClientId(UUID clientId);
	Optional<ClientPaymentMethod> findByClientIdAndPaymentMethodCode(UUID clientId, String code);
	long countByClientIdAndActiveTrue(UUID clientId);
}
