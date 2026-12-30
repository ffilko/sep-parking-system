package psp.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import psp.model.PayPalPayment;
import psp.model.TransactionStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PayPalPaymentRepository extends JpaRepository<PayPalPayment, UUID> {
	@Query("""
          select p.transactionId from PayPalPayment p, Transaction t
          where t.id = p.transactionId and t.status = :status
          and (p.pollAfter is null or p.pollAfter <= :now)
          order by p.pollAfter nulls first, p.transactionId
          """)
	List<UUID> dueForPolling(@Param("status")TransactionStatus status, @Param("now") Instant now, Pageable page);
}
