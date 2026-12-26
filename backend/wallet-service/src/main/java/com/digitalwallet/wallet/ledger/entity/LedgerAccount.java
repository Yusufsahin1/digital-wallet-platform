package com.digitalwallet.wallet.ledger.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.enums.LedgerAccountType;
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
@Table(name = "ledger_accounts")
public class LedgerAccount {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "wallet_id")
	private UUID walletId;

	@Enumerated(EnumType.STRING)
	@Column(name = "account_type", nullable = false, length = 16)
	private LedgerAccountType accountType;

	@Column(nullable = false, length = 3)
	private String currency;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected LedgerAccount() {
	}

	public static LedgerAccount forWallet(UUID walletId) {
		LedgerAccount account = new LedgerAccount();
		account.walletId = Objects.requireNonNull(walletId);
		account.accountType = LedgerAccountType.WALLET;
		account.currency = "TRY";
		return account;
	}

	public UUID getId() {
		return id;
	}

	public UUID getWalletId() {
		return walletId;
	}

	public LedgerAccountType getAccountType() {
		return accountType;
	}

	public String getCurrency() {
		return currency;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
