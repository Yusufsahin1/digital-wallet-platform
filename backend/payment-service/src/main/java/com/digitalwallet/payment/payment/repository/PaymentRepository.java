package com.digitalwallet.payment.payment.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.payment.dto.PaymentResponse;
import com.digitalwallet.payment.payment.entity.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface PaymentRepository extends Repository<Payment, UUID> {

	Payment saveAndFlush(Payment payment);

	Optional<Payment> findById(UUID id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Payment> findForSettlementById(UUID id);

	Optional<Payment> findByCustomerIdAndIdempotencyKey(UUID customerId, UUID idempotencyKey);

	String HISTORY_SELECT = """
			select new com.digitalwallet.payment.payment.dto.PaymentResponse(
				p.id, m.merchantCode, p.amount, p.currency, p.status, p.failureReason, p.createdAt, p.updatedAt)
			from Payment p join Merchant m on m.id = p.merchantId
			""";

	@Query(HISTORY_SELECT + "where p.customerId = ?1 order by p.createdAt desc, p.id desc")
	Slice<PaymentResponse> findSent(UUID customerId, Pageable pageable);

	@Query(HISTORY_SELECT + "where m.userId = ?1 order by p.createdAt desc, p.id desc")
	Slice<PaymentResponse> findReceived(UUID merchantUserId, Pageable pageable);
}
