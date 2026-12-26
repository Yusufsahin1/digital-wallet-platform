package com.digitalwallet.wallet.repository;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.WalletStatus;
import com.digitalwallet.wallet.enums.WalletType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${WALLET_TEST_DB_URL}",
		"spring.datasource.password=${WALLET_TEST_DB_PASSWORD}"
})
@Transactional
class WalletRepositoryIT {

	@Autowired
	private WalletRepository walletRepository;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void loadsTheSameWalletByOwnerAndNumber() {
		UUID userId = UUID.randomUUID();
		Wallet wallet = walletRepository.saveAndFlush(Wallet.create(userId, WalletType.MERCHANT));
		entityManager.clear();

		Wallet stored = walletRepository.findByUserId(userId).orElseThrow();
		assertThat(stored.getId()).isNotNull().isEqualTo(wallet.getId());
		assertThat(stored.getWalletType()).isEqualTo(WalletType.MERCHANT);
		assertThat(stored.getCreatedAt()).isNotNull();
		assertThat(stored.getUpdatedAt()).isNotNull();
		assertThat(walletRepository.findByWalletNumber(wallet.getWalletNumber()).map(Wallet::getId))
				.contains(stored.getId());
		assertThat(walletRepository.findByUserId(UUID.randomUUID())).isEmpty();
	}

	@Test
	void closedWalletStillReservesItsOwner() {
		UUID owner = UUID.randomUUID();
		Wallet wallet = walletRepository.saveAndFlush(Wallet.create(owner, WalletType.CUSTOMER));
		jdbcTemplate.update("UPDATE wallets SET status = 'CLOSED' WHERE id = ?", wallet.getId());

		assertThatThrownBy(() -> walletRepository.saveAndFlush(Wallet.create(owner, WalletType.CUSTOMER)))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasStackTraceContaining("wallets_user_id_unique");
	}

	@Test
	void rejectsDuplicateNumbersForDifferentOwners() {
		Wallet wallet = walletRepository.saveAndFlush(Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER));
		assertThatThrownBy(() -> jdbcTemplate.update(
				"INSERT INTO wallets (id, user_id, wallet_number, wallet_type) VALUES (?, ?, ?, 'MERCHANT')",
				UUID.randomUUID(), UUID.randomUUID(), wallet.getWalletNumber()))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasStackTraceContaining("wallets_number_unique");
	}

	@Test
	void preservesLeadingZerosAndAcceptsTheExactCustomerLimit() {
		UUID owner = UUID.randomUUID();
		jdbcTemplate.update("""
				INSERT INTO wallets (id, user_id, wallet_number, wallet_type, balance)
				VALUES (?, ?, '000000012345', 'CUSTOMER', 250000.00)
				""", UUID.randomUUID(), owner);
		Wallet wallet = walletRepository.findByUserId(owner).orElseThrow();
		assertThat(wallet.getWalletNumber()).isEqualTo("000000012345");
		assertThat(wallet.getBalance()).isEqualTo(new BigDecimal("250000.00"));
		assertThat(wallet.getCurrency()).isEqualTo("TRY");
		assertThat(wallet.getStatus()).isEqualTo(WalletStatus.ACTIVE);
	}

	@Test
	void customerLimitDoesNotApplyToMerchants() {
		Wallet wallet = walletRepository.saveAndFlush(Wallet.create(UUID.randomUUID(), WalletType.MERCHANT));
		assertThat(jdbcTemplate.update("UPDATE wallets SET balance = 250000.01 WHERE id = ?", wallet.getId()))
				.isEqualTo(1);
	}

	@ParameterizedTest
	@CsvSource({
			"12345678901, CUSTOMER, 0, TRY, ACTIVE, wallets_number_format",
			"12345678901a, CUSTOMER, 0, TRY, ACTIVE, wallets_number_format",
			"123456789012, ADMIN, 0, TRY, ACTIVE, wallets_type_valid",
			"123456789012, CUSTOMER, -0.01, TRY, ACTIVE, wallets_balance_valid",
			"123456789012, MERCHANT, NaN, TRY, ACTIVE, wallets_balance_valid",
			"123456789012, CUSTOMER, 250000.01, TRY, ACTIVE, wallets_customer_balance_limit",
			"123456789012, CUSTOMER, 0, USD, ACTIVE, wallets_currency_valid",
			"123456789012, CUSTOMER, 0, TRY, UNKNOWN, wallets_status_valid"
	})
	void enforcesConstraintsOnDirectInserts(String number, String type, String balance,
			String currency, String status, String constraint) {
		assertThatThrownBy(() -> jdbcTemplate.update("""
				INSERT INTO wallets (id, user_id, wallet_number, wallet_type, balance, currency, status)
				VALUES (?, ?, ?, ?, CAST(? AS numeric), ?, ?)
				""", UUID.randomUUID(), UUID.randomUUID(), number, type, balance, currency, status))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasStackTraceContaining(constraint);
	}
}
