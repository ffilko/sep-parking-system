package crypto.payment;

import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CryptoPaymentRepository extends JpaRepository<CryptoPayment, UUID> {
    Optional<CryptoPayment> findByAttemptId(UUID attemptId);

    Optional<CryptoPayment> findByPaymentReference(UUID paymentReference);

    Optional<CryptoPayment> findByCheckoutTokenHash(String checkoutTokenHash);

    Optional<CryptoPayment> findFirstByPspTransactionIdOrderByCreatedAtDescIdDesc(UUID pspTransactionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CryptoPayment p where p.id = :id")
    Optional<CryptoPayment> findForUpdate(UUID id);

    @Query("""
            select p.id from CryptoPayment p
            where p.status = crypto.payment.CryptoPaymentStatus.WAITING_FOR_PAYMENT
              and p.expiresAt <= :now
            order by p.expiresAt, p.id
            """)
    List<UUID> dueForExpiry(Instant now, Pageable page);
}
