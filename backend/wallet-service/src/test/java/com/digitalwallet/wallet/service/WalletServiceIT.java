package com.digitalwallet.wallet.service;

import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.WalletAlreadyExistsException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.exception.WalletNumberGenerationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;

@SpringBootTest(properties = {
		"spring.datasource.url=${WALLET_TEST_DB_URL}",
		"spring.datasource.password=${WALLET_TEST_DB_PASSWORD}"
})
class WalletServiceIT {

	@Autowired
	private WalletService walletService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private final UUID owner = UUID.randomUUID();
	private final UUID otherOwner = UUID.randomUUID();
	private final UUID secondOwner = UUID.randomUUID();
	private final UUID thirdOwner = UUID.randomUUID();

	@AfterEach
	void removeCommittedFixtures() {
		jdbcTemplate.update("DELETE FROM wallets WHERE user_id IN (?, ?, ?, ?)", owner, otherOwner, secondOwner, thirdOwner);
	}

	@Test
	void eachOwnerCanOnlyOpenAndReadTheirOwnWallet() {
		assertThatThrownBy(() -> walletService.current(owner)).isInstanceOf(WalletNotFoundException.class);
		var opened = walletService.openWallet(owner, WalletType.CUSTOMER);
		assertThat(walletService.current(owner).id()).isEqualTo(opened.id());
		assertThatThrownBy(() -> walletService.current(otherOwner)).isInstanceOf(WalletNotFoundException.class);
		assertThatThrownBy(() -> walletService.openWallet(owner, WalletType.CUSTOMER))
				.isInstanceOf(WalletAlreadyExistsException.class);
	}

	@Test
	void retriesWithAFreshTransactionAfterNumberCollision() {
		Wallet first = conflictingWallet(otherOwner);
		Wallet second = Wallet.create(owner, WalletType.CUSTOMER);
		try (var factory = mockStatic(Wallet.class)) {
			factory.when(() -> Wallet.create(owner, WalletType.CUSTOMER)).thenReturn(first, second);
			var opened = walletService.openWallet(owner, WalletType.CUSTOMER);
			assertThat(opened.walletNumber()).isEqualTo(second.getWalletNumber());
			factory.verify(() -> Wallet.create(owner, WalletType.CUSTOMER), times(2));
		}
		assertThat(walletService.current(otherOwner).walletNumber()).isEqualTo(first.getWalletNumber());
		assertThat(walletService.current(owner).walletNumber()).isEqualTo(second.getWalletNumber());
	}

	@Test
	void stopsAfterThreeNumberCollisions() {
		Wallet first = conflictingWallet(otherOwner);
		Wallet second = conflictingWallet(secondOwner);
		Wallet third = conflictingWallet(thirdOwner);
		try (var factory = mockStatic(Wallet.class)) {
			factory.when(() -> Wallet.create(owner, WalletType.CUSTOMER)).thenReturn(first, second, third);
			assertThatThrownBy(() -> walletService.openWallet(owner, WalletType.CUSTOMER))
					.isInstanceOf(WalletNumberGenerationException.class);
			factory.verify(() -> Wallet.create(owner, WalletType.CUSTOMER), times(3));
		}
		assertThatThrownBy(() -> walletService.current(owner)).isInstanceOf(WalletNotFoundException.class);
	}

	private Wallet conflictingWallet(UUID existingOwner) {
		Wallet candidate = Wallet.create(owner, WalletType.CUSTOMER);
		jdbcTemplate.update("""
				INSERT INTO wallets (id, user_id, wallet_number, wallet_type)
				VALUES (?, ?, ?, 'CUSTOMER')
				""", UUID.randomUUID(), existingOwner, candidate.getWalletNumber());
		return candidate;
	}
}
