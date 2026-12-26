package com.digitalwallet.wallet.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.digitalwallet.wallet.enums.WalletStatus;
import com.digitalwallet.wallet.enums.WalletType;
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
@Table(name = "wallets")
public class Wallet {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;

	@Column(name = "wallet_number", nullable = false, length = 12, updatable = false)
	private String walletNumber;

	@Enumerated(EnumType.STRING)
	@Column(name = "wallet_type", nullable = false, length = 16, updatable = false)
	private WalletType walletType;

	@Column(nullable = false, precision = 19, scale = 2)
	private BigDecimal balance;

	@Column(nullable = false, length = 3, updatable = false)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private WalletStatus status;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Wallet() {
	}

	public static Wallet create(UUID userId, WalletType walletType) {
		Wallet wallet = new Wallet();
		wallet.userId = Objects.requireNonNull(userId);
		wallet.walletType = Objects.requireNonNull(walletType);
		long number = ThreadLocalRandom.current().nextLong(1_000_000_000_000L);
		wallet.walletNumber = String.format(Locale.ROOT, "%012d", number);
		wallet.balance = new BigDecimal("0.00");
		wallet.currency = "TRY";
		wallet.status = WalletStatus.ACTIVE;
		return wallet;
	}

	public UUID getId() {
		return id;
	}

	public UUID getUserId() {
		return userId;
	}

	public String getWalletNumber() {
		return walletNumber;
	}

	public WalletType getWalletType() {
		return walletType;
	}

	public BigDecimal getBalance() {
		return balance;
	}

	public String getCurrency() {
		return currency;
	}

	public WalletStatus getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}
}
