package com.digitalwallet.payment.payment.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.payment.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface PaymentRepository extends Repository<Payment, UUID> {

	Payment saveAndFlush(Payment payment);

	Optional<Payment> findById(UUID id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Payment p where p.id = ?1")
	Optional<Payment> findForSettlement(UUID id);

	Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, UUID idempotencyKey);
}
