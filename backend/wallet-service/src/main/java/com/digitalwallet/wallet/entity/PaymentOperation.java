package com.digitalwallet.wallet.entity;

import java.math.BigDecimal;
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
@Table(name = "payment_operations")
public class PaymentOperation {

	@Id
	private UUID paymentId;

	@Column(nullable = false)
	private UUID customerId;

	@Column(nullable = false)
	private UUID merchantUserId;

	@Column(nullable = false, precision = 7, scale = 2)
	private BigDecimal amount;

	@Column(nullable = false, length = 3)
	private String currency;

	private UUID transactionId;

	@Enumerated(EnumType.STRING)
	@Column(length = 32)
	private PaymentFailure failureReason;

	@CreationTimestamp
	@Column(nullable = false)
	private Instant createdAt;

	protected PaymentOperation() {
	}

	public PaymentOperation(UUID paymentId, UUID customerId, UUID merchantUserId,
			BigDecimal amount, UUID transactionId, PaymentFailure failureReason) {
		this.paymentId = paymentId;
		this.customerId = customerId;
		this.merchantUserId = merchantUserId;
		this.amount = amount;
		this.currency = "TRY";
		this.transactionId = transactionId;
		this.failureReason = failureReason;
	}

	public boolean matches(UUID customerId, UUID merchantUserId, BigDecimal amount) {
		return this.customerId.equals(customerId) && this.merchantUserId.equals(merchantUserId)
				&& this.amount.compareTo(amount) == 0;
	}

	public UUID getPaymentId() {
		return paymentId;
	}

	public UUID getCustomerId() {
		return customerId;
	}

	public UUID getMerchantUserId() {
		return merchantUserId;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public UUID getTransactionId() {
		return transactionId;
	}

	public PaymentFailure getFailureReason() {
		return failureReason;
	}
}
