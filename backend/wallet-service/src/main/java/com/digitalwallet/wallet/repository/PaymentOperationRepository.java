package com.digitalwallet.wallet.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.PaymentOperation;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface PaymentOperationRepository extends Repository<PaymentOperation, UUID> {

	// Serialize attempts even when the payment operation and both wallets are absent.
	@Query(value = "select 1 from pg_advisory_xact_lock(hashtextextended(cast(?1 as text), 60401))", nativeQuery = true)
	int lockPayment(UUID paymentId);

	Optional<PaymentOperation> findById(UUID paymentId);

	PaymentOperation save(PaymentOperation operation);
}
