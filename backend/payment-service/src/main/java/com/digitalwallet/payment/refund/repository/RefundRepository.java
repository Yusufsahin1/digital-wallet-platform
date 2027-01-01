package com.digitalwallet.payment.refund.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.refund.entity.Refund;
import org.springframework.data.repository.Repository;

public interface RefundRepository extends Repository<Refund, UUID> {

	Refund saveAndFlush(Refund refund);

	Optional<Refund> findById(UUID id);

	Optional<Refund> findByPaymentIdAndIdempotencyKey(UUID paymentId, UUID idempotencyKey);
}
