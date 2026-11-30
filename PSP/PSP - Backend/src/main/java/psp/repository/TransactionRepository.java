package psp.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import psp.model.Transaction;

import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {
	Optional<Transaction> findByClientIdAndMerchantOrderId(UUID clientId, String merchantOrderId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from Transaction t where t.id = :id")
	Optional<Transaction> findForPaymentStart(@Param("id") UUID id);
}
