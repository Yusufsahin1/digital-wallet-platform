package com.digitalwallet.wallet.entity;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.enums.WalletStatus;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.BalanceLimitExceededException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.InvalidAmountException;
import com.digitalwallet.wallet.exception.InvalidTransferException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WalletTest {

	@Test
	void opensAnActiveTryWalletWithZeroBalance() {
		UUID userId = UUID.randomUUID();
		Wallet wallet = Wallet.create(userId, WalletType.CUSTOMER);

		assertThat(wallet.getUserId()).isEqualTo(userId);
		assertThat(wallet.getWalletType()).isEqualTo(WalletType.CUSTOMER);
		assertThat(wallet.getWalletNumber()).matches("[0-9]{12}");
		assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("0.00"));
		assertThat(wallet.getCurrency()).isEqualTo("TRY");
		assertThat(wallet.getStatus()).isEqualTo(WalletStatus.ACTIVE);
	}

	@Test
	void requiresAnOwnerAndWalletType() {
		assertThatNullPointerException().isThrownBy(() -> Wallet.create(null, WalletType.CUSTOMER));
		assertThatNullPointerException().isThrownBy(() -> Wallet.create(UUID.randomUUID(), null));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"-1", "0", "0.99", "1.001", "50000.01"})
	void rejectsInvalidCashAmountsWithoutChangingBalance(BigDecimal amount) {
		Wallet wallet = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		wallet.deposit(BigDecimal.TEN);
		assertThatThrownBy(() -> wallet.deposit(amount)).isInstanceOf(InvalidAmountException.class);
		assertThatThrownBy(() -> wallet.withdraw(amount)).isInstanceOf(InvalidAmountException.class);
		assertThat(wallet.getBalance()).isEqualByComparingTo("10.00");
	}

	@Test
	void acceptsBothLimitsAndNeverOverdraws() {
		Wallet wallet = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		wallet.deposit(new BigDecimal("50000"));
		wallet.withdraw(new BigDecimal("50000.00"));
		wallet.deposit(new BigDecimal("1.000"));
		assertThatThrownBy(() -> wallet.withdraw(new BigDecimal("1.01")))
				.isInstanceOf(InsufficientBalanceException.class);
		wallet.withdraw(BigDecimal.ONE);
		assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("0.00"));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"0", "-1", "0.011", "25000.01"})
	void rejectsInvalidTransfers(BigDecimal amount) {
		Wallet sender = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		Wallet recipient = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		sender.deposit(new BigDecimal("50000"));
		assertThatThrownBy(() -> sender.transferTo(recipient, amount)).isInstanceOf(InvalidAmountException.class);
		assertThat(sender.getBalance()).isEqualByComparingTo("50000");
		assertThat(recipient.getBalance()).isZero();
	}

	@Test
	void rejectsSelfTransfersAndMerchantWallets() {
		Wallet sender = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		Wallet merchant = Wallet.create(UUID.randomUUID(), WalletType.MERCHANT);
		assertThatThrownBy(() -> sender.transferTo(sender, BigDecimal.ONE)).isInstanceOf(InvalidTransferException.class);
		assertThatThrownBy(() -> sender.transferTo(merchant, BigDecimal.ONE)).isInstanceOf(InvalidTransferException.class);
		assertThatThrownBy(() -> merchant.transferTo(sender, BigDecimal.ONE)).isInstanceOf(InvalidTransferException.class);
	}

	@Test
	void checksBothBalancesBeforeChangingEitherWallet() {
		Wallet sender = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		Wallet recipient = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		assertThatThrownBy(() -> sender.transferTo(recipient, BigDecimal.ONE))
				.isInstanceOf(InsufficientBalanceException.class);
		for (int i = 0; i < 5; i++) {
			recipient.deposit(new BigDecimal("50000"));
		}
		recipient.transferTo(sender, new BigDecimal("25000.00"));
		sender.deposit(BigDecimal.ONE);
		sender.transferTo(recipient, new BigDecimal("25000"));
		assertThatThrownBy(() -> sender.transferTo(recipient, new BigDecimal("0.01")))
				.isInstanceOf(BalanceLimitExceededException.class);
		assertThat(sender.getBalance()).isEqualByComparingTo("1.00");
		assertThat(recipient.getBalance()).isEqualByComparingTo("250000");
	}

	@Test
	void appliesTheBalanceCapOnlyToCustomers() {
		Wallet customer = Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER);
		Wallet merchant = Wallet.create(UUID.randomUUID(), WalletType.MERCHANT);
		for (int i = 0; i < 5; i++) {
			customer.deposit(new BigDecimal("50000"));
			merchant.deposit(new BigDecimal("50000"));
		}
		assertThatThrownBy(() -> customer.deposit(BigDecimal.ONE)).isInstanceOf(BalanceLimitExceededException.class);
		merchant.deposit(BigDecimal.ONE);
		assertThat(customer.getBalance()).isEqualByComparingTo("250000.00");
		assertThat(merchant.getBalance()).isEqualByComparingTo("250001.00");
	}
}
