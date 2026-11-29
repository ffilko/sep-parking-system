package psp.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import psp.model.Transaction;

import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID> {
	Optional<Transaction> findByClientIdAndMerchantOrderId(UUID clientId, String merchantOrderId);
}