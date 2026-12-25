package crypto.blockchain;

import java.util.List;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CryptoTransactionRepository extends JpaRepository<CryptoTransaction, UUID> {
    @Query("""
            select t from CryptoTransaction t
            where t.chainId = :chainId and t.transactionHash = lower(:hash)
            """)
    Optional<CryptoTransaction> findByChainIdAndTransactionHash(long chainId, String hash);

    @Query(value = """
            select id from crypto_transactions
            where status in ('PENDING','CONFIRMING') and check_after <= now()
            order by check_after, id limit 10
            """, nativeQuery = true)
    List<UUID> dueChecks();

    List<CryptoTransaction> findByPaymentIdOrderByDetectedAtAscIdAsc(UUID paymentId);

    List<CryptoTransaction> findByStatusOrderByDetectedAtAscIdAsc(CryptoTransactionStatus status, Pageable page);
}
