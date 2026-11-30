package psp.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import psp.model.Transaction;

import java.util.Optional;
import java.util.UUID;
import java.util.List;
import java.time.Instant;
import org.springframework.data.domain.Pageable;
import psp.model.TransactionStatus;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {
	Optional<Transaction> findByClientIdAndMerchantOrderId(UUID clientId, String merchantOrderId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from Transaction t where t.id = :id")
	Optional<Transaction> findForPaymentStart(@Param("id") UUID id);

	@Query("""
			select t.id from Transaction t where t.bankPaymentId is not null and t.status = :status
			and (t.bankPollAfter is null or t.bankPollAfter <= :now)
			order by t.bankPollAfter nulls first, t.id
			""")
	List<UUID> dueBankPolls(TransactionStatus status, Instant now, Pageable page);

	@Query("""
			select t.id from Transaction t where t.callbackDeliveredAt is null
			and t.callbackAfter <= :now order by t.callbackAfter, t.id
			""")
	List<UUID> dueCallbacks(Instant now, Pageable page);
}
