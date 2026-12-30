package com.digitalwallet.payment.payment.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.exception.InvalidPaymentStateException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "payments")
public class Payment {

	private static final BigDecimal MIN_AMOUNT = new BigDecimal("0.01");
	private static final BigDecimal MAX_AMOUNT = new BigDecimal("50000.00");

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, updatable = false)
	private UUID customerId;

	@Column(nullable = false, updatable = false)
	private UUID merchantId;

	@Column(nullable = false, precision = 7, scale = 2, updatable = false)
	private BigDecimal amount;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(nullable = false, length = 3, updatable = false)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private PaymentStatus status;

	@Column(nullable = false, updatable = false)
	private UUID idempotencyKey;

	private UUID walletTransactionId;

	@Column(length = 100)
	private String failureReason;

	@Version
	private long version;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(nullable = false)
	private Instant updatedAt;

	protected Payment() {
	}

	public static Payment create(UUID customerId, UUID merchantId, BigDecimal amount, UUID idempotencyKey) {
		if (amount == null || amount.compareTo(MIN_AMOUNT) < 0 || amount.compareTo(MAX_AMOUNT) > 0
				|| amount.stripTrailingZeros().scale() > 2) {
			throw new IllegalArgumentException("Invalid TRY payment amount");
		}
		Payment payment = new Payment();
		payment.customerId = Objects.requireNonNull(customerId);
		payment.merchantId = Objects.requireNonNull(merchantId);
		payment.amount = amount.setScale(2, RoundingMode.UNNECESSARY);
		payment.currency = "TRY";
		payment.idempotencyKey = Objects.requireNonNull(idempotencyKey);
		payment.status = PaymentStatus.PENDING;
		return payment;
	}

	public void complete(UUID walletTransactionId) {
		requireStatus(PaymentStatus.PENDING);
		this.walletTransactionId = Objects.requireNonNull(walletTransactionId);
		status = PaymentStatus.COMPLETED;
	}

	public void fail(String reason) {
		requireStatus(PaymentStatus.PENDING);
		if (reason == null || reason.isBlank() || reason.length() > 100) {
			throw new IllegalArgumentException("Invalid payment failure reason");
		}
		failureReason = reason.strip();
		status = PaymentStatus.FAILED;
	}

	public void startRefund() {
		requireStatus(PaymentStatus.COMPLETED);
		status = PaymentStatus.REFUND_PENDING;
	}

	public void completeRefund() {
		requireStatus(PaymentStatus.REFUND_PENDING);
		status = PaymentStatus.REFUNDED;
	}

	public void failRefund() {
		requireStatus(PaymentStatus.REFUND_PENDING);
		status = PaymentStatus.COMPLETED;
	}

	private void requireStatus(PaymentStatus expected) {
		if (status != expected) {
			throw new InvalidPaymentStateException(expected, status);
		}
	}

	public UUID getId() {
		return id;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public UUID getMerchantId() {
		return merchantId;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public String getCurrency() {
		return currency;
	}

	public PaymentStatus getStatus() {
		return status;
	}

	public UUID getIdempotencyKey() {
		return idempotencyKey;
	}

	public UUID getWalletTransactionId() {
		return walletTransactionId;
	}

	public String getFailureReason() {
		return failureReason;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
