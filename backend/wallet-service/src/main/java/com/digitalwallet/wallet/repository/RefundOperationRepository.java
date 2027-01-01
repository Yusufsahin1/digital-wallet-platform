package com.digitalwallet.wallet.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.RefundOperation;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface RefundOperationRepository extends Repository<RefundOperation, UUID> {

	@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(cast(?1 as text), 60601))", nativeQuery = true)
	int lockRefund(UUID refundId);

	Optional<RefundOperation> findById(UUID refundId);

	boolean existsByPaymentIdAndTransactionIdIsNotNull(UUID paymentId);

	RefundOperation save(RefundOperation operation);
}
