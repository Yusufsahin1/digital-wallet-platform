package com.digitalwallet.payment.refund.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.digitalwallet.payment.refund.enums.RefundStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

@Entity
@Table(name = "refunds")
public class Refund {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, updatable = false)
	private UUID paymentId;

	@Column(nullable = false, updatable = false)
	private UUID idempotencyKey;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private RefundStatus status;

	private UUID walletTransactionId;

	@Column(length = 100)
	private String failureReason;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(nullable = false)
	private Instant updatedAt;

	protected Refund() {
	}

	public Refund(UUID paymentId, UUID idempotencyKey) {
		this.paymentId = Objects.requireNonNull(paymentId);
		this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
		status = RefundStatus.PENDING;
	}

	public void complete(UUID transactionId) {
		requirePending();
		walletTransactionId = Objects.requireNonNull(transactionId);
		status = RefundStatus.COMPLETED;
	}

	public void fail(String reason) {
		requirePending();
		if (reason == null || reason.isBlank() || reason.length() > 100) {
			throw new IllegalArgumentException("Invalid refund failure reason");
		}
		failureReason = reason;
		status = RefundStatus.FAILED;
	}

	private void requirePending() {
		if (status != RefundStatus.PENDING) {
			throw new IllegalStateException("Refund attempt already settled");
		}
	}

	public UUID getId() {
		return id;
	}

	public UUID getPaymentId() {
		return paymentId;
	}

	public RefundStatus getStatus() {
		return status;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public UUID getWalletTransactionId() {
		return walletTransactionId;
	}
}
