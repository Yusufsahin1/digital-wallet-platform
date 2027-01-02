package com.digitalwallet.wallet.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import com.digitalwallet.wallet.enums.PaymentFailure;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.BalanceLimitExceededException;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InactiveWalletException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.InvalidAmountException;
import com.digitalwallet.wallet.exception.InvalidTransferException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.outbox.FinancialEvent;
import com.digitalwallet.wallet.repository.WalletRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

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
	@Autowired private WalletRepository walletRepository;
	@Autowired private WalletTransactionService service;
	@Autowired private WalletPaymentService walletPaymentService;
	@Autowired private WalletRefundService walletRefundService;
	@Autowired private TransactionTemplate transaction;
	@Autowired private EntityManager entityManager;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ObjectMapper objectMapper;

	private final UUID owner = UUID.randomUUID();
	private final UUID key = UUID.randomUUID();

	@Test
	void recordsVersionedEventsWithUserIdsInFundsDirection() {
		UUID recipient = UUID.randomUUID();
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		String number = walletService.openWallet(recipient, WalletType.CUSTOMER).walletNumber();
		walletService.openWallet(merchant, WalletType.MERCHANT);

		var deposit = service.deposit(owner, key, BigDecimal.TEN);
		assertEvent(deposit.transactionId(), "MoneyDeposited", "10.00", null, owner, null, null);
		var withdrawal = service.withdraw(owner, UUID.randomUUID(), new BigDecimal("1.500"));
		assertEvent(withdrawal.transactionId(), "MoneyWithdrawn", "1.50", owner, null, null, null);
		var transfer = service.transfer(owner, UUID.randomUUID(), number, new BigDecimal("0.01"));
		assertEvent(transfer.transactionId(), "TransferCompleted", "0.01", owner, recipient, null, null);
		UUID paymentId = UUID.randomUUID();
		var payment = walletPaymentService.process(paymentId, owner, merchant, BigDecimal.ONE, "TRY");
		assertEvent(payment.getTransactionId(), "PaymentPosted", "1.00", owner, merchant, paymentId, null);
		UUID refundId = UUID.randomUUID();
		var refund = walletRefundService.process(refundId, paymentId);
		walletRefundService.process(refundId, paymentId);
		assertEvent(refund.getTransactionId(), "RefundPosted", "1.00", merchant, owner, paymentId, refundId);
	}

	private void assertEvent(UUID transactionId, String type, String amount, UUID source, UUID destination,
			UUID paymentId, UUID refundId) {
		var row = jdbc.queryForMap("""
				SELECT id, event_type, partition_key, payload::text AS body FROM outbox_events
				WHERE transaction_id = ? AND published_at IS NULL AND attempt_count = 0
				""", transactionId);
		assertThat(row.get("event_type")).isEqualTo(type);
		assertThat(row.get("partition_key")).isEqualTo(paymentId == null ? transactionId : paymentId);
		String body = (String) row.get("body");
		assertThat(objectMapper.readTree(body).get("amount").isString()).isTrue();
		var event = objectMapper.readValue(body, FinancialEvent.class);
		assertThat(event.occurredAt()).isBetween(Instant.EPOCH, Instant.now());
		assertThat(event).isEqualTo(new FinancialEvent((UUID) row.get("id"), type, 1, event.occurredAt(),
				transactionId, amount, "TRY", source, destination, paymentId, refundId));
	}

	@Test
	void outboxFailureRollsBackDepositAndAllowsSameKeyRetry() {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		jdbc.execute("ALTER TABLE outbox_events ADD CONSTRAINT reject_test_event CHECK (false) NOT VALID");
		try {
			assertThatThrownBy(() -> service.deposit(owner, key, BigDecimal.TEN))
					.isInstanceOf(DataIntegrityViolationException.class)
					.hasStackTraceContaining("reject_test_event");
			assertState("0", 0);
		} finally {
			jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT reject_test_event");
		}
		service.deposit(owner, key, BigDecimal.TEN);
		assertState("10", 1);
	}

	@Test
	void refundAtBalanceCapIsDurableAndNewAttemptCanSucceed() {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		for (int i = 0; i < 5; i++) {
			service.deposit(owner, UUID.randomUUID(), new BigDecimal("50000"));
		}
		var payment = walletPaymentService.process(key, owner, merchant, new BigDecimal("2.00"), "TRY");
		service.deposit(owner, UUID.randomUUID(), new BigDecimal("2"));
		UUID failedId = UUID.randomUUID();
		assertThat(walletRefundService.process(failedId, key).getFailureReason())
				.isEqualTo(PaymentFailure.BALANCE_LIMIT_EXCEEDED);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE partition_key = ?",
				Integer.class, key)).isOne();
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("2");

		service.withdraw(owner, UUID.randomUUID(), new BigDecimal("2"));
		assertThat(walletRefundService.process(failedId, key).getFailureReason())
				.isEqualTo(PaymentFailure.BALANCE_LIMIT_EXCEEDED);
		UUID refundId = UUID.randomUUID();
		assertThat(walletRefundService.findResult(refundId)).isEmpty();
		var posted = walletRefundService.process(refundId, key);
		assertThat(walletRefundService.findResult(refundId).orElseThrow().getTransactionId())
				.isEqualTo(posted.getTransactionId());
		assertThat(walletRefundService.findResult(failedId).orElseThrow().getFailureReason())
				.isEqualTo(PaymentFailure.BALANCE_LIMIT_EXCEEDED);
		assertThat(walletRefundService.process(refundId, key).getTransactionId()).isEqualTo(posted.getTransactionId());
		assertThatThrownBy(() -> walletRefundService.process(refundId, UUID.randomUUID()))
				.isInstanceOf(IdempotencyConflictException.class);
		assertThat(posted.getTransactionId()).isNotNull().isNotEqualTo(payment.getTransactionId());
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("250000");
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("0");
		assertThat(service.history(owner, 0, 10).items()).anySatisfy(item -> {
			assertThat(item.transactionId()).isEqualTo(posted.getTransactionId());
			assertThat(item.transactionType()).isEqualTo(TransactionType.REFUND);
			assertThat(item.amount()).isEqualByComparingTo("2.00");
		});
		assertThat(service.history(merchant, 0, 5).items()).anySatisfy(item -> {
			assertThat(item.transactionId()).isEqualTo(posted.getTransactionId());
			assertThat(item.amount()).isEqualByComparingTo("-2.00");
		});
	}

	@Test
	void competingRefundIdsCannotBothPost() throws Exception {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY");
		service.deposit(merchant, UUID.randomUUID(), BigDecimal.TEN);
		var start = new CyclicBarrier(2);
		try (var pool = newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Boolean> refund = () -> {
				start.await(10, TimeUnit.SECONDS);
				try {
					return walletRefundService.process(UUID.randomUUID(), key).getTransactionId() != null;
				} catch (IdempotencyConflictException exception) {
					return false;
				}
			};
			var first = pool.submit(refund);
			var second = pool.submit(refund);
			assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(true, false);
		}
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("10");
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("10");
	}

	@Test
	void refundRejectsAnUnpostedPaymentAndInsufficientMerchantFunds() {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		UUID failedPayment = UUID.randomUUID();
		walletPaymentService.process(failedPayment, owner, merchant, BigDecimal.ONE, "TRY");
		assertThatThrownBy(() -> walletRefundService.process(UUID.randomUUID(), failedPayment))
				.isInstanceOf(IllegalStateException.class);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		walletPaymentService.process(key, owner, merchant, BigDecimal.TEN, "TRY");
		service.withdraw(merchant, UUID.randomUUID(), BigDecimal.TEN);
		var result = walletRefundService.process(UUID.randomUUID(), key);
		assertThat(result.getFailureReason()).isEqualTo(PaymentFailure.INSUFFICIENT_FUNDS);
		assertThat(result.getTransactionId()).isNull();
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("0");
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("0");
	}

	@Test
	void refundRollbackPreservesOriginalPaymentAndAllowsSameAttempt() {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		walletPaymentService.process(key, owner, merchant, BigDecimal.TEN, "TRY");
		UUID refundId = UUID.randomUUID();
		transaction.executeWithoutResult(status -> {
			assertThat(walletRefundService.process(refundId, key).getTransactionId()).isNotNull();
			entityManager.flush();
			status.setRollbackOnly();
		});
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("0");
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("10");
		assertThat(service.history(merchant, 0, 5).items()).noneMatch(item -> item.transactionType() == TransactionType.REFUND);
		assertThat(walletRefundService.process(refundId, key).getTransactionId()).isNotNull();
	}

	@Test
	void postsAndReplaysPaymentWithTwoLedgerEntries() {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		service.deposit(owner, UUID.randomUUID(), new BigDecimal("50000.00"));
		var posted = walletPaymentService.process(key, owner, merchant, new BigDecimal("50000.000"), "TRY");
		assertThat(posted.getTransactionId()).isNotNull();
		assertThat(posted.getFailureReason()).isNull();
		assertThat(walletPaymentService.findResult(key).orElseThrow().getTransactionId()).isEqualTo(posted.getTransactionId());
		assertThat(walletPaymentService.process(key, owner, merchant, new BigDecimal("50000"), "TRY").getTransactionId())
				.isEqualTo(posted.getTransactionId());
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("0.00");
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("50000.00");
		assertThat(service.history(owner, 0, 5).items()).anySatisfy(item -> {
			assertThat(item.transactionId()).isEqualTo(posted.getTransactionId());
			assertThat(item.transactionType()).isEqualTo(TransactionType.PAYMENT);
			assertThat(item.amount()).isEqualByComparingTo("-50000.00");
		});
		assertThat(service.history(merchant, 0, 5).items()).singleElement().satisfies(item -> {
			assertThat(item.transactionId()).isEqualTo(posted.getTransactionId());
			assertThat(item.amount()).isEqualByComparingTo("50000.00");
		});
		assertThatThrownBy(() -> walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY"))
				.isInstanceOf(IdempotencyConflictException.class);
		assertThatThrownBy(() -> walletPaymentService.process(key, owner, UUID.randomUUID(), new BigDecimal("50000"), "TRY"))
				.isInstanceOf(IdempotencyConflictException.class);
	}

	@Test
	void persistsMissingWalletAndInsufficientFundsEvenAfterFunding() {
		UUID merchant = UUID.randomUUID();
		assertThat(walletPaymentService.findResult(key)).isEmpty();
		assertThat(walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY").getFailureReason())
				.isEqualTo(PaymentFailure.WALLET_NOT_FOUND);
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		UUID unfunded = UUID.randomUUID();
		assertThat(walletPaymentService.process(unfunded, owner, merchant, BigDecimal.ONE, "TRY").getFailureReason())
				.isEqualTo(PaymentFailure.INSUFFICIENT_FUNDS);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		assertThat(walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY").getFailureReason())
				.isEqualTo(PaymentFailure.WALLET_NOT_FOUND);
		assertThat(walletPaymentService.process(unfunded, owner, merchant, BigDecimal.ONE, "TRY").getFailureReason())
				.isEqualTo(PaymentFailure.INSUFFICIENT_FUNDS);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE partition_key IN (?, ?)",
				Integer.class, key, unfunded)).isZero();
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("0.00");
	}

	@Test
	void serializesConflictingPaymentRequestsEvenWithoutWallets() throws Exception {
		var barrier = new CyclicBarrier(2);
		try (var pool = newFixedThreadPool(2)) {
			List<Future<Boolean>> requests = new ArrayList<>();
			for (int i = 0; i < 2; i++) {
				UUID customer = UUID.randomUUID();
				requests.add(pool.submit(() -> {
					barrier.await(10, TimeUnit.SECONDS);
					try {
						return walletPaymentService.process(key, customer, owner, BigDecimal.ONE, "TRY")
								.getFailureReason() == PaymentFailure.WALLET_NOT_FOUND;
					} catch (IdempotencyConflictException exception) {
						return false;
					}
				}));
			}
			assertThat(List.of(requests.get(0).get(15, TimeUnit.SECONDS), requests.get(1).get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(true, false);
		}
	}

	@Test
	void concurrentPaymentReplaysPostOnce() throws Exception {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		var barrier = new CyclicBarrier(2);
		try (var pool = newFixedThreadPool(2)) {
			java.util.concurrent.Callable<UUID> pay = () -> {
				barrier.await(10, TimeUnit.SECONDS);
				return walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY").getTransactionId();
			};
			var first = pool.submit(pay);
			var second = pool.submit(pay);
			assertThat(first.get(15, TimeUnit.SECONDS)).isNotNull().isEqualTo(second.get(15, TimeUnit.SECONDS));
		}
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("9.00");
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("1.00");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE partition_key = ?",
				Integer.class, key)).isOne();
	}

	@Test
	void competingPaymentsWithDifferentIdsCannotOverspend() throws Exception {
		UUID merchant = UUID.randomUUID();
		UUID another = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		walletService.openWallet(another, WalletType.MERCHANT);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.ONE);
		var barrier = new CyclicBarrier(2);
		try (var pool = newFixedThreadPool(2)) {
			var first = pool.submit(() -> {
				barrier.await(10, TimeUnit.SECONDS);
				return walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY");
			});
			var second = pool.submit(() -> {
				barrier.await(10, TimeUnit.SECONDS);
				return walletPaymentService.process(UUID.randomUUID(), owner, another, BigDecimal.ONE, "TRY");
			});
			var results = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
			assertThat(results).filteredOn(result -> result.getTransactionId() != null).hasSize(1);
			assertThat(results).filteredOn(result -> result.getFailureReason() == PaymentFailure.INSUFFICIENT_FUNDS)
					.hasSize(1);
		}
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("0.00");
		assertThat(walletService.current(merchant).balance().add(walletService.current(another).balance()))
				.isEqualByComparingTo("1.00");
	}

	@Test
	void rejectsInvalidInputsAndWalletCombinationsWithoutPosting() {
		UUID recipient = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(recipient, WalletType.CUSTOMER);
		assertThatThrownBy(() -> walletPaymentService.process(key, owner, recipient, new BigDecimal("0.011"), "TRY"))
				.isInstanceOf(InvalidAmountException.class);
		assertThatThrownBy(() -> walletPaymentService.process(key, owner, recipient, BigDecimal.ONE, "USD"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(walletPaymentService.findResult(key)).isEmpty();
		assertThat(walletPaymentService.process(key, owner, recipient, BigDecimal.ONE, "TRY").getFailureReason())
				.isEqualTo(PaymentFailure.INVALID_WALLET_TYPE);
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(merchant, WalletType.MERCHANT);
		jdbc.update("UPDATE wallets SET status = 'FROZEN' WHERE user_id = ?", merchant);
		assertThat(walletPaymentService.process(UUID.randomUUID(), owner, merchant, BigDecimal.ONE, "TRY").getFailureReason())
				.isEqualTo(PaymentFailure.INACTIVE_WALLET);
		assertThat(service.history(owner, 0, 5).items()).isEmpty();
	}

	@Test
	void rollbackRemovesPaymentResultLedgerAndBalanceChanges() {
		UUID merchant = UUID.randomUUID();
		walletService.openWallet(owner, WalletType.CUSTOMER);
		walletService.openWallet(merchant, WalletType.MERCHANT);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		transaction.executeWithoutResult(status -> {
			assertThat(walletPaymentService.process(key, owner, merchant, BigDecimal.ONE, "TRY").getTransactionId()).isNotNull();
			entityManager.flush();
			status.setRollbackOnly();
		});
		assertThat(walletPaymentService.findResult(key)).isEmpty();
		assertThat(service.history(merchant, 0, 5).items()).isEmpty();
		assertThat(walletService.current(merchant).balance()).isEqualByComparingTo("0.00");
		assertThat(walletService.current(owner).balance()).isEqualByComparingTo("10.00");
	}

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
		assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE transaction_id = ?", Integer.class, id))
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
	void transferQueryLocksBothRowsUntilTransactionEnds() {
		var sender = walletService.openWallet(owner, WalletType.CUSTOMER);
		var recipient = walletService.openWallet(UUID.randomUUID(), WalletType.CUSTOMER);
		var unrelated = walletService.openWallet(UUID.randomUUID(), WalletType.CUSTOMER);
		String probe = "SELECT id FROM wallets WHERE id IN (?, ?, ?) FOR UPDATE SKIP LOCKED";
		try (var pool = newFixedThreadPool(1)) {
			transaction.executeWithoutResult(status -> {
				var locked = walletRepository.findTransferWalletsForUpdate(owner, recipient.walletNumber());
				assertThat(locked).extracting(w -> w.getId().toString()).hasSize(2).isSorted();
				// A separate thread uses a different connection from the transaction holding the locks.
				var available = CompletableFuture.supplyAsync(() ->
						jdbc.queryForList(probe, UUID.class, sender.id(), recipient.id(), unrelated.id()), pool);
				assertThat(available.orTimeout(10, TimeUnit.SECONDS).join()).containsExactly(unrelated.id());
			});
		}
		assertThat(jdbc.queryForList(probe, UUID.class, sender.id(), recipient.id(), unrelated.id()))
				.containsExactlyInAnyOrder(sender.id(), recipient.id(), unrelated.id());
	}

	@Test
	void concurrentTransferRetriesShareOneReceiptAndOneCredit() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		UUID recipient = UUID.randomUUID();
		String number = walletService.openWallet(recipient, WalletType.CUSTOMER).walletNumber();
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);

		var results = race(5, i -> service.transfer(owner, key, number, BigDecimal.ONE));

		assertThat(results).containsOnly(results.getFirst());
		assertThat(service.history(recipient, 0, 20).items()).singleElement()
				.satisfies(item -> assertThat(item.transactionId()).isEqualTo(results.getFirst().transactionId()));
		assertWalletState(owner, "9.00", 2, 2);
		assertWalletState(recipient, "1.00", 1, 0);
	}

	@Test
	void concurrentTransfersWithOneKeyCannotCreditDifferentRecipients() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		var recipients = List.of(UUID.randomUUID(), UUID.randomUUID());
		var numbers = recipients.stream().map(id -> walletService.openWallet(id, WalletType.CUSTOMER).walletNumber())
				.toList();

		var results = race(2, i -> {
			try {
				service.transfer(owner, key, numbers.get(i), BigDecimal.ONE);
				return true;
			} catch (IdempotencyConflictException expected) {
				return false;
			}
		});

		assertThat(results).containsExactlyInAnyOrder(true, false);
		assertWalletState(owner, "9.00", 2, 2);
		assertWalletState(recipients.get(results.indexOf(true)), "1.00", 1, 0);
		assertWalletState(recipients.get(results.indexOf(false)), "0.00", 0, 0);
	}

	@Test
	void competingTransfersCannotSpendTheSameBalanceTwice() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		service.deposit(owner, UUID.randomUUID(), new BigDecimal("1000"));
		var recipients = List.of(UUID.randomUUID(), UUID.randomUUID());
		var numbers = recipients.stream().map(id -> walletService.openWallet(id, WalletType.CUSTOMER).walletNumber())
				.toList();

		var results = race(2, i -> {
			try {
				service.transfer(owner, UUID.randomUUID(), numbers.get(i), new BigDecimal("800"));
				return true;
			} catch (InsufficientBalanceException expected) {
				return false;
			}
		});

		assertThat(results).containsExactlyInAnyOrder(true, false);
		assertWalletState(owner, "200.00", 2, 2);
		assertWalletState(recipients.get(results.indexOf(true)), "800.00", 1, 0);
		assertWalletState(recipients.get(results.indexOf(false)), "0.00", 0, 0);
	}

	@Test
	void concurrentCreditsCannotExceedRecipientLimit() throws Exception {
		String number = walletService.openWallet(owner, WalletType.CUSTOMER).walletNumber();
		for (int i = 0; i < 4; i++) {
			service.deposit(owner, UUID.randomUUID(), new BigDecimal("50000"));
		}
		service.deposit(owner, UUID.randomUUID(), new BigDecimal("49999"));
		var senders = List.of(UUID.randomUUID(), UUID.randomUUID());
		for (UUID sender : senders) {
			walletService.openWallet(sender, WalletType.CUSTOMER);
			service.deposit(sender, UUID.randomUUID(), BigDecimal.ONE);
		}

		var results = race(2, i -> {
			try {
				service.transfer(senders.get(i), UUID.randomUUID(), number, BigDecimal.ONE);
				return true;
			} catch (BalanceLimitExceededException expected) {
				return false;
			}
		});

		assertThat(results).containsExactlyInAnyOrder(true, false);
		assertWalletState(owner, "250000.00", 6, 5);
		assertWalletState(senders.get(results.indexOf(true)), "0.00", 2, 2);
		assertWalletState(senders.get(results.indexOf(false)), "1.00", 1, 1);
	}

	@Test
	void oppositeTransfersCompleteWithIndependentSenderKeys() throws Exception {
		UUID other = UUID.randomUUID();
		String first = walletService.openWallet(owner, WalletType.CUSTOMER).walletNumber();
		String second = walletService.openWallet(other, WalletType.CUSTOMER).walletNumber();
		service.deposit(owner, UUID.randomUUID(), BigDecimal.TEN);
		service.deposit(other, UUID.randomUUID(), BigDecimal.TEN);

		// The same key is independent for different sending wallets.
		var results = race(2, i -> i == 0
				? service.transfer(owner, key, second, new BigDecimal("4"))
				: service.transfer(other, key, first, BigDecimal.ONE));

		assertThat(results.getFirst().transactionId()).isNotEqualTo(results.getLast().transactionId());
		assertWalletState(owner, "7.00", 3, 2);
		assertWalletState(other, "13.00", 3, 2);
	}

	@Test
	void concurrentRetriesPostOnlyOnce() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		var results = race(5, i -> service.deposit(owner, key, BigDecimal.TEN));
		assertThat(results).containsOnly(results.getFirst());
		assertState("10.00", 1);
	}

	@Test
	void competingWithdrawalsCannotSpendTheSameMoneyTwice() throws Exception {
		walletService.openWallet(owner, WalletType.CUSTOMER);
		service.deposit(owner, key, new BigDecimal("1000"));
		var results = race(2, i -> {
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
		assertWalletState(owner, balance, count, count);
	}

	private void assertWalletState(UUID userId, String balance, int entries, int receipts) {
		var wallet = walletService.current(userId);
		UUID walletId = wallet.id();
		assertThat(wallet.balance()).isEqualByComparingTo(balance);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM wallet_receipts WHERE wallet_id = ?",
				Integer.class, walletId)).isEqualTo(receipts);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM outbox_events o JOIN ledger_entries e ON e.transaction_id = o.transaction_id
				JOIN ledger_accounts a ON a.id = e.account_id WHERE a.wallet_id = ?
				""", Integer.class, walletId)).isEqualTo(entries);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM ledger_entries e JOIN ledger_accounts a ON a.id = e.account_id
				WHERE a.wallet_id = ?
				""", Integer.class, walletId)).isEqualTo(entries);
		assertThat(jdbc.queryForObject("""
				SELECT coalesce(sum(e.amount), 0) FROM ledger_entries e JOIN ledger_accounts a ON a.id = e.account_id
				WHERE a.wallet_id = ?
				""", BigDecimal.class, walletId)).isEqualByComparingTo(balance);
	}

	private static <T> List<T> race(int workers, IntFunction<T> operation) throws Exception {
		var barrier = new CyclicBarrier(workers);
		try (var pool = newFixedThreadPool(workers)) {
			List<Future<T>> tasks = new ArrayList<>();
			for (int i = 0; i < workers; i++) {
				int worker = i;
				tasks.add(pool.submit(() -> {
					barrier.await(10, TimeUnit.SECONDS);
					return operation.apply(worker);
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
