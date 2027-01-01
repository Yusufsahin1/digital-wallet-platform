package com.digitalwallet.wallet.entity;

import java.time.Instant;
import java.util.UUID;

import com.digitalwallet.wallet.enums.PaymentFailure;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "refund_operations")
public class RefundOperation {

	@Id
	private UUID refundId;

	@Column(nullable = false)
	private UUID paymentId;

	private UUID transactionId;

	@Enumerated(EnumType.STRING)
	@Column(length = 32)
	private PaymentFailure failureReason;

	@CreationTimestamp
	@Column(nullable = false)
	private Instant createdAt;

	protected RefundOperation() {
	}

	public RefundOperation(UUID refundId, UUID paymentId, UUID transactionId, PaymentFailure failureReason) {
		this.refundId = refundId;
		this.paymentId = paymentId;
		this.transactionId = transactionId;
		this.failureReason = failureReason;
	}

	public UUID getRefundId() {
		return refundId;
	}

	public UUID getPaymentId() {
		return paymentId;
	}

	public UUID getTransactionId() {
		return transactionId;
	}

	public PaymentFailure getFailureReason() {
		return failureReason;
	}
}
