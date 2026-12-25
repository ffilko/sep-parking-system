package crypto.outbox;

import jakarta.persistence.LockModeType;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    @Query("""
            select e.id from OutboxEvent e
            where e.processedAt is null and e.nextAttemptAt <= :now
            order by e.nextAttemptAt, e.id
            """)
    List<UUID> dueForDelivery(Instant now, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select e from OutboxEvent e
            where e.id = :id and e.processedAt is null and e.nextAttemptAt <= :now
            """)
    Optional<OutboxEvent> findDueForUpdate(UUID id, Instant now);
}
