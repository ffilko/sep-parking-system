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
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CryptoPayment> findLockedByCheckoutTokenHash(String checkoutTokenHash);

    // Serialize quote allocation across service instances on this chain.
    @Query(value = "select 1 from pg_advisory_xact_lock(:chainId)", nativeQuery = true)
    int lockQuotes(long chainId);

    @Query("""
            select p.expectedAmountWei from CryptoPayment p
            where p.chainId = :chainId and lower(p.recipientAddress) = lower(:address)
              and p.expectedAmountWei between :minimum and :maximum
            """)
    List<java.math.BigInteger> reservedAmounts(long chainId, String address,
                                              java.math.BigInteger minimum, java.math.BigInteger maximum);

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
