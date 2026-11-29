package psp.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import psp.model.PaymentMethod;

import java.util.Optional;
import java.util.UUID;

public interface PaymentMethodRepository extends JpaRepository<PaymentMethod, UUID> {
	Optional<PaymentMethod> findByCode(String code);
}
