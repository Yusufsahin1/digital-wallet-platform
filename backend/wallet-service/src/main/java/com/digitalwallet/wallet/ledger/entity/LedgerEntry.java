package com.digitalwallet.wallet.ledger.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "transaction_id", nullable = false)
	private UUID transactionId;

	@Column(name = "account_id", nullable = false)
	private UUID accountId;

	@Column(nullable = false, precision = 19, scale = 2)
	private BigDecimal amount;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected LedgerEntry() {
	}

	public static LedgerEntry create(UUID transactionId, UUID accountId, BigDecimal amount) {
		LedgerEntry entry = new LedgerEntry();
		entry.transactionId = Objects.requireNonNull(transactionId);
		entry.accountId = Objects.requireNonNull(accountId);
		entry.amount = amount.setScale(2, RoundingMode.UNNECESSARY);
		if (entry.amount.signum() == 0 || entry.amount.precision() > 19) {
			throw new IllegalArgumentException("Invalid entry amount");
		}
		return entry;
	}

	public UUID getId() {
		return id;
	}

	public UUID getTransactionId() {
		return transactionId;
	}

	public UUID getAccountId() {
		return accountId;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
