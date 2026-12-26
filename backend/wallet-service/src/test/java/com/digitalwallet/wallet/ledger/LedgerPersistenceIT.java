package com.digitalwallet.wallet.ledger;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.ledger.entity.LedgerAccount;
import com.digitalwallet.wallet.ledger.entity.LedgerEntry;
import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import com.digitalwallet.wallet.ledger.enums.LedgerAccountType;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.ledger.repository.LedgerAccountRepository;
import com.digitalwallet.wallet.ledger.repository.LedgerEntryRepository;
import com.digitalwallet.wallet.ledger.repository.LedgerTransactionRepository;
import com.digitalwallet.wallet.repository.WalletRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
class LedgerPersistenceIT {

	@Autowired private WalletRepository wallets;
	@Autowired private LedgerAccountRepository accounts;
	@Autowired private LedgerTransactionRepository transactions;
	@Autowired private LedgerEntryRepository entries;
	@Autowired private EntityManager entityManager;
	@Autowired private JdbcTemplate jdbc;

	private UUID systemId;
	private UUID walletAccountId;

	@BeforeEach
	void createAccounts() {
		systemId = accounts.findByAccountTypeAndCurrency(LedgerAccountType.SYSTEM, "TRY").orElseThrow().getId();
		Wallet wallet = wallets.saveAndFlush(Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER));
		walletAccountId = accounts.save(LedgerAccount.forWallet(wallet.getId())).getId();
		entityManager.flush();
		entityManager.clear();
		assertThat(accounts.findByWalletId(wallet.getId()).orElseThrow().getId()).isEqualTo(walletAccountId);
	}

	@Test
	void storesBothSidesAndTheirExactReversal() {
		var deposit = postDeposit();
		var reversal = transactions.save(LedgerTransaction.reverse(deposit));
		entry(reversal, walletAccountId, "-10");
		entry(reversal, systemId, "10");
		checkDeferredConstraints();
		entityManager.clear();

		assertThat(entries.findByTransactionId(deposit.getId())).extracting(LedgerEntry::getAmount)
				.containsExactlyInAnyOrder(new BigDecimal("-10.00"), new BigDecimal("10.00"));
		assertThat(transactions.findById(reversal.getId()).orElseThrow().getReversalOf()).isEqualTo(deposit.getId());
	}

	@ParameterizedTest
	@ValueSource(strings = {"empty", "one-sided", "unbalanced", "wrong-total", "wrong-direction"})
	void rejectsInvalidDepositsWhenConstraintsRun(String scenario) {
		var transaction = transactions.save(LedgerTransaction.create(TransactionType.DEPOSIT, BigDecimal.TEN));
		switch (scenario) {
			case "empty" -> { }
			case "one-sided" -> entry(transaction, systemId, "-10");
			case "unbalanced" -> {
				entry(transaction, systemId, "-10");
				entry(transaction, walletAccountId, "9");
			}
			case "wrong-total" -> {
				entry(transaction, systemId, "-9");
				entry(transaction, walletAccountId, "9");
			}
			case "wrong-direction" -> {
				entry(transaction, walletAccountId, "-10");
				entry(transaction, systemId, "10");
			}
			default -> throw new AssertionError(scenario);
		}
		entityManager.flush();
		assertThatThrownBy(this::checkDeferredConstraints).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void supportsWithdrawalAndWalletToWalletTransfer() {
		var withdrawal = transactions.save(LedgerTransaction.create(TransactionType.WITHDRAWAL, BigDecimal.TEN));
		entry(withdrawal, walletAccountId, "-10");
		entry(withdrawal, systemId, "10");

		Wallet recipient = wallets.saveAndFlush(Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER));
		UUID destination = accounts.save(LedgerAccount.forWallet(recipient.getId())).getId();
		var transfer = transactions.save(LedgerTransaction.create(TransactionType.TRANSFER, BigDecimal.ONE));
		entry(transfer, walletAccountId, "-1");
		entry(transfer, destination, "1");
		checkDeferredConstraints();
		assertThat(entries.findByTransactionId(transfer.getId())).hasSize(2);
	}

	@Test
	void cannotAppendAnotherEntryAfterValidation() {
		var deposit = postDeposit();
		checkDeferredConstraints();
		Wallet other = wallets.saveAndFlush(Wallet.create(UUID.randomUUID(), WalletType.CUSTOMER));
		UUID otherAccount = accounts.save(LedgerAccount.forWallet(other.getId())).getId();
		entry(deposit, otherAccount, "1");
		assertThatThrownBy(entityManager::flush).hasStackTraceContaining("ledger_one_entry_per_sign");
	}

	@Test
	void cannotReverseTheSameTransactionTwice() {
		var original = postDeposit();
		var reversal = transactions.save(LedgerTransaction.reverse(original));
		entry(reversal, walletAccountId, "-10");
		entry(reversal, systemId, "10");
		checkDeferredConstraints();
		transactions.save(LedgerTransaction.reverse(original));
		assertThatThrownBy(entityManager::flush).hasStackTraceContaining("ledger_one_reversal");
	}

	@Test
	void cannotReverseInTheOriginalDirection() {
		var reversal = transactions.save(LedgerTransaction.reverse(postDeposit()));
		entry(reversal, systemId, "-10");
		entry(reversal, walletAccountId, "10");
		assertThatThrownBy(this::checkDeferredConstraints)
				.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("offset the original");
	}

	@ParameterizedTest
	@ValueSource(strings = {"UPDATE ledger_entries SET amount = 1", "DELETE FROM ledger_entries",
			"UPDATE ledger_transactions SET amount = 1", "DELETE FROM ledger_transactions",
			"UPDATE ledger_accounts SET currency = 'TRY'", "DELETE FROM ledger_accounts", "TRUNCATE ledger_entries"})
	void rejectsDirectChanges(String sql) {
		postDeposit();
		checkDeferredConstraints();
		assertThatThrownBy(() -> jdbc.execute(sql))
				.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("append-only");
	}

	@Test
	void preventsAnotherSystemAccount() {
		assertThatThrownBy(() -> jdbc.update(
				"INSERT INTO ledger_accounts (id, account_type) VALUES (gen_random_uuid(), 'SYSTEM')"))
				.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("ledger_one_system_per_currency");
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "0.001", "100000000000000000", "NaN", "Infinity"})
	void rejectsInvalidAmountsWithoutRounding(String value) {
		assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO ledger_transactions (id, transaction_type, amount)
				VALUES (gen_random_uuid(), 'DEPOSIT', CAST(? AS numeric))
				""", value)).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("ledger_transaction_amount");
	}

	@Test
	void rejectsTwoEntriesOnTheSameAccount() {
		var transaction = transactions.save(LedgerTransaction.create(TransactionType.TRANSFER, BigDecimal.TEN));
		entry(transaction, walletAccountId, "-10");
		entry(transaction, walletAccountId, "10");
		assertThatThrownBy(entityManager::flush).hasStackTraceContaining("ledger_distinct_accounts");
	}

	private LedgerTransaction postDeposit() {
		var transaction = transactions.save(LedgerTransaction.create(TransactionType.DEPOSIT, BigDecimal.TEN));
		entry(transaction, systemId, "-10");
		entry(transaction, walletAccountId, "10");
		return transaction;
	}

	private void entry(LedgerTransaction transaction, UUID accountId, String amount) {
		entries.save(LedgerEntry.create(transaction.getId(), accountId, new BigDecimal(amount)));
	}

	private void checkDeferredConstraints() {
		entityManager.flush();
		// The test rolls back, so force the same validation that normally runs at commit.
		jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
	}
}
