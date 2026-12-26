package com.digitalwallet.wallet.service;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.WalletAlreadyExistsException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.exception.WalletNumberGenerationException;
import com.digitalwallet.wallet.ledger.entity.LedgerAccount;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;

@SpringBootTest(properties = {
		"spring.datasource.url=${WALLET_TEST_DB_URL}",
		"spring.datasource.password=${WALLET_TEST_DB_PASSWORD}"
})
class WalletServiceIT {

	// Committed ledger rows are immutable. Keep the entire fixture in a disposable schema.
	private static final String SCHEMA = "wallet_it_" + UUID.randomUUID().toString().replace("-", "");

	@DynamicPropertySource
	static void isolateSchema(DynamicPropertyRegistry registry) {
		registry.add("spring.flyway.default-schema", () -> SCHEMA);
		registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA);
	}

	@AfterAll
	static void removeTestSchema(@Autowired JdbcTemplate jdbc) {
		jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
	}

	@Autowired
	private WalletService walletService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private LedgerService ledgerService;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private EntityManager entityManager;

	private final UUID owner = UUID.randomUUID();
	private final UUID otherOwner = UUID.randomUUID();
	private final UUID secondOwner = UUID.randomUUID();
	private final UUID thirdOwner = UUID.randomUUID();

	@Test
	void eachOwnerCanOnlyOpenAndReadTheirOwnWallet() {
		assertThatThrownBy(() -> walletService.current(owner)).isInstanceOf(WalletNotFoundException.class);
		var opened = walletService.openWallet(owner, WalletType.CUSTOMER);
		assertThat(jdbcTemplate.queryForObject(
				"SELECT count(*) FROM ledger_accounts WHERE wallet_id = ? AND account_type = 'WALLET'",
				Integer.class, opened.id())).isOne();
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

	@Test
	void rollsBackWalletWhenAccountCreationFails() {
		try (var accounts = mockStatic(LedgerAccount.class)) {
			accounts.when(() -> LedgerAccount.forWallet(any(UUID.class)))
					.thenThrow(new IllegalStateException("Account creation failed"));
			assertThatThrownBy(() -> walletService.openWallet(owner, WalletType.CUSTOMER))
					.isInstanceOf(IllegalStateException.class).hasMessage("Account creation failed");
		}
		assertThatThrownBy(() -> walletService.current(owner)).isInstanceOf(WalletNotFoundException.class);
	}

	@Test
	void requiresAnExistingTransaction() {
		assertThatThrownBy(() -> ledgerService.recordDeposit(UUID.randomUUID(), BigDecimal.ONE))
				.isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void postsEqualAndOppositeEntriesOnTheCorrectAccounts() {
		UUID first = walletService.openWallet(owner, WalletType.CUSTOMER).id();
		UUID second = walletService.openWallet(otherOwner, WalletType.MERCHANT).id();
		UUID deposit = transactionTemplate.execute(s -> ledgerService.recordDeposit(first, new BigDecimal("12.34")));
		UUID withdrawal = transactionTemplate.execute(s -> ledgerService.recordWithdrawal(first, new BigDecimal("2.34")));
		UUID transfer = transactionTemplate.execute(s -> ledgerService.recordTransfer(first, second, BigDecimal.ONE));

		assertEntry(deposit, null, "-12.34");
		assertEntry(deposit, first, "12.34");
		assertEntry(withdrawal, first, "-2.34");
		assertEntry(withdrawal, null, "2.34");
		assertEntry(transfer, first, "-1.00");
		assertEntry(transfer, second, "1.00");
	}

	@Test
	void rollsBackFlushedEntriesWithTheCallingTransaction() {
		UUID walletId = walletService.openWallet(owner, WalletType.CUSTOMER).id();
		UUID transactionId = transactionTemplate.execute(status -> {
			UUID id = ledgerService.recordDeposit(walletId, BigDecimal.TEN);
			entityManager.flush();
			assertEntry(id, walletId, "10.00");
			status.setRollbackOnly();
			return id;
		});
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM ledger_transactions WHERE id = ?",
				Integer.class, transactionId)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM ledger_entries WHERE transaction_id = ?",
				Integer.class, transactionId)).isZero();
	}

	@Test
	void rejectsMissingOrIdenticalAccounts() {
		UUID id = walletService.openWallet(owner, WalletType.CUSTOMER).id();
		assertThatThrownBy(() -> transactionTemplate.execute(s -> ledgerService.recordTransfer(id, id, BigDecimal.ONE)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> transactionTemplate.execute(s -> ledgerService.recordDeposit(UUID.randomUUID(), BigDecimal.ONE)))
				.isInstanceOf(IllegalStateException.class);
	}

	private void assertEntry(UUID transactionId, UUID walletId, String amount) {
		BigDecimal stored = jdbcTemplate.queryForObject("""
				SELECT e.amount FROM ledger_entries e JOIN ledger_accounts a ON a.id = e.account_id
				WHERE e.transaction_id = ? AND a.wallet_id IS NOT DISTINCT FROM CAST(? AS uuid)
				""", BigDecimal.class, transactionId, walletId);
		assertThat(stored).isEqualByComparingTo(amount);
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
