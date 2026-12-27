package com.digitalwallet.wallet.entity;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "wallet_receipts")
public class WalletReceipt {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "wallet_id", nullable = false)
	private UUID walletId;

	@Column(name = "idempotency_key", nullable = false)
	private UUID idempotencyKey;

	@Column(name = "transaction_id", nullable = false)
	private UUID transactionId;

	@Column(name = "balance_after", nullable = false, precision = 19, scale = 2)
	private BigDecimal balanceAfter;

	protected WalletReceipt() {
	}

	public WalletReceipt(Wallet wallet, UUID idempotencyKey, UUID transactionId) {
		this.walletId = wallet.getId();
		this.idempotencyKey = idempotencyKey;
		this.transactionId = transactionId;
		this.balanceAfter = wallet.getBalance();
	}

	public UUID getTransactionId() {
		return transactionId;
	}

	public BigDecimal getBalanceAfter() {
		return balanceAfter;
	}
}
