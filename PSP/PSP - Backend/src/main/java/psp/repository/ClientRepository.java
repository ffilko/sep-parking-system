package psp.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import psp.model.Client;

import java.util.Optional;
import java.util.UUID;

public interface ClientRepository extends JpaRepository<Client, UUID> {
	Optional<Client> findByMerchantId(String merchantId);
	Optional<Client> findByUser_Username(String username);
	Optional<Client> findByUser_Id(UUID userId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from Client c where c.id = :id")
	Optional<Client> findByIdForUpdate(@Param("id") UUID id);
}
