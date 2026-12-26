package com.digitalwallet.wallet.ledger.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.enums.TransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "ledger_transactions")
public class LedgerTransaction {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Enumerated(EnumType.STRING)
	@Column(name = "transaction_type", nullable = false, length = 16)
	private TransactionType transactionType;

	@Column(nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@Column(nullable = false, length = 3)
	private String currency;

	@Column(name = "reversal_of")
	private UUID reversalOf;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected LedgerTransaction() {
	}

	public static LedgerTransaction create(TransactionType type, BigDecimal amount) {
		if (type == TransactionType.REVERSAL) {
			throw new IllegalArgumentException("A reversal requires the original transaction");
		}
		return new LedgerTransaction(type, amount);
	}

	public static LedgerTransaction reverse(LedgerTransaction original) {
		if (original.transactionType == TransactionType.REVERSAL) {
			throw new IllegalArgumentException("Cannot reverse a reversal");
		}
		LedgerTransaction reversal = new LedgerTransaction(TransactionType.REVERSAL, original.amount);
		reversal.reversalOf = Objects.requireNonNull(original.id);
		return reversal;
	}

	private LedgerTransaction(TransactionType type, BigDecimal amount) {
		this.transactionType = Objects.requireNonNull(type);
		this.amount = amount.setScale(2, RoundingMode.UNNECESSARY);
		if (this.amount.signum() <= 0 || this.amount.precision() > 19) {
			throw new IllegalArgumentException("Invalid transaction amount");
		}
		this.currency = "TRY";
	}

	public UUID getId() {
		return id;
	}

	public TransactionType getTransactionType() {
		return transactionType;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public String getCurrency() {
		return currency;
	}

	public UUID getReversalOf() {
		return reversalOf;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
