package com.digitalwallet.payment.payment.repository;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${PAYMENT_TEST_DB_URL}",
		"spring.datasource.password=${PAYMENT_TEST_DB_PASSWORD}"
})
@Transactional
class PaymentRepositoryIT {

	@Autowired
	private PaymentRepository repository;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private EntityManager entityManager;

	private final UUID customer = UUID.randomUUID();
	private final UUID merchant = UUID.randomUUID();
	private final UUID key = UUID.randomUUID();

	@BeforeEach
	void createMerchant() {
		UUID application = UUID.randomUUID();
		UUID owner = UUID.randomUUID();
		jdbc.update("""
				insert into merchant_applications
				(id, user_id, business_name, business_description, status, reviewed_by, reviewed_at)
				values (?, ?, 'Cafe', 'Coffee', 'APPROVED', ?, now())
				""", application, owner, UUID.randomUUID());
		jdbc.update("""
				insert into merchants (id, user_id, application_id, merchant_code, business_name)
				values (?, ?, ?, 'MRC-12345678', 'Cafe')
				""", merchant, owner, application);
	}

	private Payment savePending() {
		return repository.saveAndFlush(Payment.create(customer, merchant, new BigDecimal("250.50"), key));
	}

	private Payment reload(Payment payment) {
		entityManager.flush();
		entityManager.clear();
		return repository.findById(payment.getId()).orElseThrow();
	}

	@Test
	void preservesPaymentIdentityAndWalletReferenceThroughRefund() {
		var payment = savePending();
		UUID id = payment.getId();
		UUID posting = UUID.randomUUID();
		entityManager.clear();
		payment = repository.findByCustomerIdAndIdempotencyKey(customer, key).orElseThrow();
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(payment.getMerchantId()).isEqualTo(merchant);
		assertThat(payment.getCurrency()).isEqualTo("TRY");
		assertThat(payment.getAmount()).isEqualByComparingTo("250.50");
		payment.complete(posting);
		payment = reload(payment);
		payment.startRefund();
		payment = reload(payment);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
		payment.failRefund();
		payment = reload(payment);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
		payment.startRefund();
		payment = reload(payment);
		payment.completeRefund();
		payment = reload(payment);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(payment.getId()).isEqualTo(id);
		assertThat(payment.getWalletTransactionId()).isEqualTo(posting);
		assertThat(payment.getUpdatedAt()).isAfterOrEqualTo(payment.getCreatedAt());
	}

	@Test
	void persistsDefinitiveFailure() {
		var payment = savePending();
		payment.fail("INSUFFICIENT_FUNDS");
		var failed = reload(payment);
		assertThat(failed.getStatus()).isEqualTo(PaymentStatus.FAILED);
		assertThat(failed.getFailureReason()).isEqualTo("INSUFFICIENT_FUNDS");
		assertThat(failed.getWalletTransactionId()).isNull();
	}

	@Test
	void keyIsUniquePerCustomer() {
		savePending();
		UUID other = UUID.randomUUID();
		assertThat(repository.findByCustomerIdAndIdempotencyKey(other, key)).isEmpty();
		repository.saveAndFlush(Payment.create(other, merchant, BigDecimal.ONE, key));
		assertThatThrownBy(() -> repository.saveAndFlush(Payment.create(customer, merchant, BigDecimal.ONE, key)))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void walletPostingCannotSettleTwoPayments() {
		UUID posting = UUID.randomUUID();
		savePending().complete(posting);
		entityManager.flush();
		var second = Payment.create(customer, merchant, BigDecimal.ONE, UUID.randomUUID());
		second.complete(posting);
		assertThatThrownBy(() -> repository.saveAndFlush(second)).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void stalePendingCopyCannotOverwriteSettlement() {
		var stale = savePending();
		var current = reload(stale);
		current.complete(UUID.randomUUID());
		entityManager.flush();
		stale.fail("DECLINED");
		assertThatThrownBy(() -> repository.saveAndFlush(stale)).isInstanceOf(OptimisticLockingFailureException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"amount = 0", "amount = 50000.01", "amount = 1.001", "currency = 'USD'",
			"merchant_id = gen_random_uuid()", "status = 'UNKNOWN'", "status = 'FAILED'",
			"status = 'FAILED', failure_reason = '  '", "failure_reason = 'DECLINED'",
			"wallet_transaction_id = gen_random_uuid()", "status = 'COMPLETED'",
			"status = 'REFUND_PENDING'", "status = 'REFUNDED'"
	})
	void databaseRejectsInvalidRows(String assignment) {
		UUID id = savePending().getId();
		assertThatThrownBy(() -> jdbc.update("update payments set " + assignment + " where id = ?", id))
				.isInstanceOf(DataIntegrityViolationException.class);
	}
}
