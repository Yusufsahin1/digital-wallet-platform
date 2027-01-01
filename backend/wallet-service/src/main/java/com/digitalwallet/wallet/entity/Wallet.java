package com.digitalwallet.wallet.entity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.digitalwallet.wallet.enums.WalletStatus;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.BalanceLimitExceededException;
import com.digitalwallet.wallet.exception.InactiveWalletException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.InvalidAmountException;
import com.digitalwallet.wallet.exception.InvalidTransferException;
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

	private static final BigDecimal MIN_TRANSFER_AMOUNT = new BigDecimal("0.01");
	private static final BigDecimal MAX_TRANSFER_AMOUNT = new BigDecimal("25000.00");
	private static final BigDecimal MAX_CASH_AMOUNT = new BigDecimal("50000.00");
	private static final BigDecimal CUSTOMER_BALANCE_LIMIT = new BigDecimal("250000.00");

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

	public void deposit(BigDecimal amount) {
		balance = creditedBalance(checkedAmount(amount, BigDecimal.ONE, MAX_CASH_AMOUNT));
	}

	public void withdraw(BigDecimal amount) {
		balance = debitedBalance(checkedAmount(amount, BigDecimal.ONE, MAX_CASH_AMOUNT));
	}

	public void transferTo(Wallet recipient, BigDecimal amount) {
		if (userId.equals(recipient.userId) || walletType != WalletType.CUSTOMER
				|| recipient.walletType != WalletType.CUSTOMER) {
			throw new InvalidTransferException();
		}
		BigDecimal value = checkedAmount(amount, MIN_TRANSFER_AMOUNT, MAX_TRANSFER_AMOUNT);
		moveTo(recipient, value);
	}

	public void payMerchant(Wallet recipient, BigDecimal amount) {
		if (userId.equals(recipient.userId) || walletType != WalletType.CUSTOMER
				|| recipient.walletType != WalletType.MERCHANT) {
			throw new InvalidTransferException();
		}
		moveTo(recipient, paymentAmount(amount));
	}

	public static BigDecimal paymentAmount(BigDecimal amount) {
		return normalizeAmount(amount, MIN_TRANSFER_AMOUNT, MAX_CASH_AMOUNT);
	}

	public void refundCustomer(Wallet recipient, BigDecimal amount) {
		if (userId.equals(recipient.userId) || walletType != WalletType.MERCHANT
				|| recipient.walletType != WalletType.CUSTOMER) {
			throw new InvalidTransferException();
		}
		moveTo(recipient, paymentAmount(amount));
	}

	private void moveTo(Wallet recipient, BigDecimal value) {
		requireActive();
		recipient.requireActive();
		BigDecimal remaining = debitedBalance(value);
		BigDecimal received = recipient.creditedBalance(value);
		balance = remaining;
		recipient.balance = received;
	}

	private BigDecimal creditedBalance(BigDecimal amount) {
		BigDecimal updated = balance.add(amount);
		if (updated.precision() > 19 || (walletType == WalletType.CUSTOMER
				&& updated.compareTo(CUSTOMER_BALANCE_LIMIT) > 0)) {
			throw new BalanceLimitExceededException();
		}
		return updated;
	}

	private BigDecimal debitedBalance(BigDecimal amount) {
		BigDecimal updated = balance.subtract(amount);
		if (updated.signum() < 0) {
			throw new InsufficientBalanceException();
		}
		return updated;
	}

	private void requireActive() {
		if (status != WalletStatus.ACTIVE) {
			throw new InactiveWalletException();
		}
	}

	private BigDecimal checkedAmount(BigDecimal amount, BigDecimal min, BigDecimal max) {
		requireActive();
		return normalizeAmount(amount, min, max);
	}

	private static BigDecimal normalizeAmount(BigDecimal amount, BigDecimal min, BigDecimal max) {
		if (amount == null || amount.compareTo(min) < 0
				|| amount.compareTo(max) > 0 || amount.stripTrailingZeros().scale() > 2) {
			throw new InvalidAmountException();
		}
		return amount.setScale(2, RoundingMode.UNNECESSARY);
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
