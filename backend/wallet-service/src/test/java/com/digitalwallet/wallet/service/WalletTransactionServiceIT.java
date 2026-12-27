package com.digitalwallet.wallet.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InactiveWalletException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.InvalidTransferException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import static java.util.concurrent.Executors.newFixedThreadPool;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${WALLET_TEST_DB_URL}",
		"spring.datasource.password=${WALLET_TEST_DB_PASSWORD}"
})
class WalletTransactionServiceIT {

	private static final String SCHEMA = "cash_it_" + UUID.randomUUID().toString().replace("-", "");

	@DynamicPropertySource
	static void isolateSchema(DynamicPropertyRegistry registry) {
		registry.add("spring.flyway.default-schema", () -> SCHEMA);
		registry.add("spring.datasource.hikari.connection-init-sql", () -> "SET search_path TO " + SCHEMA);
	}

	@AfterAll
	static void removeTestSchema(@Autowired JdbcTemplate jdbc) {
		jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
	}

	@Autowired private WalletService walletService;
	@Autowired private WalletTransactionService service;
	@Autowired private TransactionTemplate transaction;
	@Autowired private EntityManager entityManager;
	@Autowired private JdbcTemplate jdbc;

	private final UUID owner = UUID.randomUUID();
	private final UUID key = UUID.randomUUID();

	@Test
	void historyListsOnlyOwnerEntriesOnceWithSignedAmountsAndNewestFirst() {
		assertThatThrownBy(() -> service.history(owner, 0, 20)).isInstanceOf(WalletNotFoundException.class);
		walletService.openWallet(owner, WalletType.CUSTOMER);
		assertThat(service.history(owner, 0, 20).items()).isEmpty();
		var deposit = service.deposit(owner, key, BigDecimal.TEN);
		service.deposit(owner, key, BigDecimal.TEN);
		var withdrawal = service.withdraw(owner, UUID.randomUUID(), BigDecimal.ONE);
		UUID other = UUID.randomUUID();
		walletService.openWallet(other, WalletType.MERCHANT);
		service.deposit(other, key, BigDecimal.ONE);

		var first = service.history(owner, 0, 1);
		assertThat(first.hasNext()).isTrue();
		assertThat(first.items()).singleElement().satisfies(item -> {
			assertThat(item.transactionId()).isEqualTo(withdrawal.transactionId());
			assertThat(item.transactionType()).isEqualTo(TransactionType.WITHDRAWAL);
			assertThat(item.amount()).isEqualByComparingTo("-1.00");
			assertThat(item.currency()).isEqualTo("TRY");
			assertThat(item.createdAt()).isNotNull();
		});
		var second = service.history(owner, 1, 1);
		assertThat(second.hasNext()).isFalse();
		assertThat(second.items()).singleElement().satisfies(item -> {
			assertThat(item.transactionId()).isEqualTo(deposit.transactionId());
			assertThat(item.amount()).isEqualByComparingTo("10.00");
		});
		assertThat(service.history(owner, 2, 1).items()).isEmpty();
	}

	@Test
	void replaysTheOriginalResultAfterLaterBalanceChanges() {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		var first = service.deposit(owner, key, BigDecimal.TEN);
		assertThat(first.transactionType()).isEqualTo(TransactionType.DEPOSIT);
		assertThat(first.balanceAfter()).isEqualByComparingTo("10.00");
		assertThat(first.currency()).isEqualTo("TRY");
		UUID withdrawal = UUID.randomUUID();
		var second = service.withdraw(owner, withdrawal, BigDecimal.ONE);
		assertThat(second.transactionType()).isEqualTo(TransactionType.WITHDRAWAL);
		assertThat(second.balanceAfter()).isEqualByComparingTo("9.00");
		assertThat(service.deposit(owner, key, new BigDecimal("10.000"))).isEqualTo(first);
		assertThat(service.withdraw(owner, withdrawal, BigDecimal.ONE)).isEqualTo(second);
		assertState("9.00", 2);
	}

	@Test
	void rejectsChangedRequestsAndAllowsIndependentWalletKeys() {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		var first = service.deposit(owner, key, BigDecimal.TEN);
		assertThatThrownBy(() -> service.deposit(owner, key, BigDecimal.ONE))
				.isInstanceOf(IdempotencyConflictException.class);
		assertThatThrownBy(() -> service.withdraw(owner, key, BigDecimal.TEN))
				.isInstanceOf(IdempotencyConflictException.class);
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(merchant, WalletType.MERCHANT);
		var other = service.deposit(merchant, key, BigDecimal.TEN);
		assertThat(other.transactionId()).isNotEqualTo(first.transactionId());
		service.withdraw(merchant, UUID.randomUUID(), BigDecimal.ONE);
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("9.00");
		assertState("10.00", 1);
	}

	@Test
	void requiresAKeyAndAnExistingWallet() {
		assertThatThrownBy(() -> service.deposit(owner, key, BigDecimal.ONE))
				.isInstanceOf(WalletNotFoundException.class);
		walletService.openWallet(owner, WalletType.CUSTOMER);
		assertThatThrownBy(() -> service.deposit(owner, null, BigDecimal.ONE))
				.isInstanceOf(IllegalArgumentException.class);
		assertState("0.00", 0);
	}

	@ParameterizedTest
	@ValueSource(strings = {"FROZEN", "CLOSED"})
	void inactiveWalletRejectsBothOperations(String status) {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		jdbc.update("UPDATE wallets SET status = ? WHERE user_id = ?", status, owner);
		assertThatThrownBy(() -> service.deposit(owner, key, BigDecimal.ONE))
				.isInstanceOf(InactiveWalletException.class);
		assertThatThrownBy(() -> service.withdraw(owner, key, BigDecimal.ONE))
				.isInstanceOf(InactiveWalletException.class);
		assertState("0.00", 0);
	}

	@Test
	void rollbackAfterFlushLeavesNoBalanceChangeLedgerOrReceipt() {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		UUID id = transaction.execute(status -> {
			var result = service.deposit(owner, key, BigDecimal.TEN);
			entityManager.flush();
			assertState("10.00", 1);
			status.setRollbackOnly();
			return result.transactionId();
		});
		assertState("0.00", 0);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM ledger_transactions WHERE id = ?", Integer.class, id))
				.isZero();
		assertThat(service.deposit(owner, key, BigDecimal.TEN).transactionId()).isNotEqualTo(id);
		assertState("10.00", 1);
	}

	@Test
	void missingLedgerAccountRollsBackBalance() {
		jdbc.update("""
				INSERT INTO wallets (id, user_id, wallet_number, wallet_type)
				VALUES (gen_random_uuid(), ?, '000000000000', 'CUSTOMER')
				""", owner);
		assertThatThrownBy(() -> service.deposit(owner, key, BigDecimal.TEN)).isInstanceOf(IllegalStateException.class);
		assertState("0.00", 0);
	}

	@Test
	void transferPostsBothSidesOnceAndValidatesOriginalRecipient() {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		UUID recipient = UUID.randomUUID();
		String number = walletService.openWallet(recipient, WalletType.CUSTOMER).walletNumber();
		String other = walletService.openWallet(UUID.randomUUID(), WalletType.CUSTOMER).walletNumber();
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		var result = service.transfer(owner, key, number, new BigDecimal("0.01"));
		assertThat(result.transactionType()).isEqualTo(TransactionType.TRANSFER);
		assertThat(result.balanceAfter()).isEqualByComparingTo("9.99");
		assertThat(walletService.current(recipient).balance()).isEqualByComparingTo("0.01");
		var credit = service.history(recipient, 0, 1).items().getFirst();
		assertThat(credit.transactionId()).isEqualTo(result.transactionId());
		assertThat(credit.amount()).isEqualByComparingTo("0.01");
		service.deposit(owner, UUID.randomUUID(), BigDecimal.ONE);
		assertThat(service.transfer(owner, key, number, new BigDecimal("0.010"))).isEqualTo(result);
		assertThatThrownBy(() -> service.transfer(owner, key, other, new BigDecimal("0.01")))
				.isInstanceOf(IdempotencyConflictException.class);
		assertThatThrownBy(() -> service.transfer(owner, key, number, BigDecimal.ONE))
				.isInstanceOf(IdempotencyConflictException.class);
		assertThatThrownBy(() -> service.withdraw(owner, key, BigDecimal.ONE))
				.isInstanceOf(IdempotencyConflictException.class);
		assertState("10.99", 3);
		assertThat(service.history(recipient, 0, 20).items()).hasSize(1);
	}

	@Test
	void failedTransferLeavesBothBalancesAndReceiptUntouched() {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		UUID recipient = UUID.randomUUID();
		String number = walletService.openWallet(recipient, WalletType.CUSTOMER).walletNumber();
		assertThatThrownBy(() -> service.transfer(owner, key, "missing", BigDecimal.ONE))
				.isInstanceOf(InvalidTransferException.class);
		jdbc.update("UPDATE wallets SET status = 'FROZEN' WHERE user_id = ?", recipient);
		assertThatThrownBy(() -> service.transfer(owner, key, number, BigDecimal.ONE))
				.isInstanceOf(InactiveWalletException.class);
		jdbc.update("UPDATE wallets SET status = 'ACTIVE' WHERE user_id = ?", recipient);
		transaction.executeWithoutResult(status -> {
			service.transfer(owner, key, number, BigDecimal.ONE);
			entityManager.flush();
			status.setRollbackOnly();
		});
		assertState("10.00", 1);
		assertThat(walletService.current(recipient).balance()).isZero();
		assertThat(service.history(recipient, 0, 20).items()).isEmpty();
		service.transfer(owner, key, number, BigDecimal.ONE);
		assertState("9.00", 2);
	}

	@Test
	void concurrentRetriesPostOnlyOnce() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		var results = race(5, () -> service.deposit(owner, key, BigDecimal.TEN));
		assertThat(results).containsOnly(results.getFirst());
		assertState("10.00", 1);
	}

	@Test
	void competingWithdrawalsCannotSpendTheSameMoneyTwice() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		service.deposit(owner, key, new BigDecimal("1000"));
		var results = race(2, () -> {
			try {
				service.withdraw(owner, UUID.randomUUID(), new BigDecimal("800"));
				return true;
			} catch (InsufficientBalanceException expected) {
				return false;
			}
		});
		assertThat(results).containsExactlyInAnyOrder(true, false);
		assertState("200.00", 2);
	}

	private void assertState(String balance, int count) {
		var wallet = walletService.current(owner);
		UUID walletId = wallet.id();
		assertThat(wallet.balance()).isEqualByComparingTo(balance);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM wallet_receipts WHERE wallet_id = ?",
				Integer.class, walletId)).isEqualTo(count);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM ledger_entries e JOIN ledger_accounts a ON a.id = e.account_id
				WHERE a.wallet_id = ?
				""", Integer.class, walletId)).isEqualTo(count);
		assertThat(jdbc.queryForObject("""
				SELECT coalesce(sum(e.amount), 0) FROM ledger_entries e JOIN ledger_accounts a ON a.id = e.account_id
				WHERE a.wallet_id = ?
				""", BigDecimal.class, walletId)).isEqualByComparingTo(balance);
	}

	private static <T> List<T> race(int workers, Callable<T> operation) throws Exception {
		var barrier = new CyclicBarrier(workers);
		try (var pool = newFixedThreadPool(workers)) {
			List<Future<T>> tasks = new ArrayList<>();
			for (int i = 0; i < workers; i++) {
				tasks.add(pool.submit(() -> {
					barrier.await(10, TimeUnit.SECONDS);
					return operation.call();
				}));
			}
			List<T> results = new ArrayList<>();
			for (var task : tasks) {
				results.add(task.get(15, TimeUnit.SECONDS));
			}
			return results;
		}
	}
}
