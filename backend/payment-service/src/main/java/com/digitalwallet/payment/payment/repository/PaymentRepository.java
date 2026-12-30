package com.digitalwallet.payment.payment.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.payment.entity.Payment;
import org.springframework.data.repository.Repository;

public interface PaymentRepository extends Repository<Payment, UUID> {

	Payment saveAndFlush(Payment payment);

	Optional<Payment> findById(UUID id);

	Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, UUID idempotencyKey);
}
