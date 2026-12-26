package com.digitalwallet.wallet.entity;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.enums.WalletStatus;
import com.digitalwallet.wallet.enums.WalletType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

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
}
