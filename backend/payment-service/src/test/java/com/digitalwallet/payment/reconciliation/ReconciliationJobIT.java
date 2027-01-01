package com.digitalwallet.payment.reconciliation;

import java.util.UUID;

import com.digitalwallet.payment.payment.service.WalletPostingService;
import com.digitalwallet.payment.refund.service.RefundService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
		"spring.datasource.url=${PAYMENT_TEST_DB_URL}",
		"spring.datasource.password=${PAYMENT_TEST_DB_PASSWORD}",
		"payment.reconciliation.interval=1h",
		"payment.reconciliation.minimum-age=60s",
		"payment.reconciliation.batch-size=2"
})
@Transactional
class ReconciliationJobIT {

	@Autowired private ReconciliationJob reconciliationJob;
	@Autowired private JdbcTemplate jdbcTemplate;
	@MockitoBean private WalletPostingService walletPostingService;
	@MockitoBean private RefundService refundService;

	private final UUID merchantId = UUID.randomUUID();

	@BeforeEach
	void createMerchant() {
		jdbcTemplate.update("""
				with application as (
				    insert into merchant_applications (id,user_id,business_name,business_description,status,reviewed_by,reviewed_at)
				    values (gen_random_uuid(),gen_random_uuid(),'Cafe','Coffee','APPROVED',gen_random_uuid(),now())
				    returning id,user_id
				)
				insert into merchants (id,user_id,application_id,merchant_code,business_name)
				select ?,user_id,id,'MRC-98765432','Cafe' from application
				""", merchantId);
	}

	private UUID payment(int ageMinutes) {
		return jdbcTemplate.queryForObject("""
				insert into payments (id,customer_id,merchant_id,amount,currency,status,idempotency_key,created_at)
				values (gen_random_uuid(),gen_random_uuid(),?,10,'TRY','PENDING',gen_random_uuid(),now()-?*interval '1 minute')
				returning id
				""", UUID.class, merchantId, ageMinutes);
	}

	@Test
	void skipsRecentRowsAndPersistsCappedBackoff() {
		UUID id = payment(0);
		reconciliationJob.run();
		verifyNoInteractions(walletPostingService);
		jdbcTemplate.update("update payments set created_at=now()-interval '1 day' where id=?", id);
		for (int minutes : new int[] {1, 2, 4, 8, 15, 15}) {
			reconciliationJob.run();
			assertThat(jdbcTemplate.queryForObject("""
					select extract(epoch from next_check_at-now())::int from payments where id=?
					""", Integer.class, id)).isBetween(minutes * 60, minutes * 60 + 5);
			jdbcTemplate.update("update payments set next_check_at=now()-interval '1 minute' where id=?", id);
		}
	}

	@Test
	void limitsPaymentsAndContinuesAfterFailureWithoutStarvingRefunds() {
		UUID oldest = payment(10);
		UUID next = payment(9);
		UUID later = payment(8);
		UUID original = payment(20);
		jdbcTemplate.update("update payments set status='REFUND_PENDING',wallet_transaction_id=gen_random_uuid() where id=?", original);
		UUID refundId = jdbcTemplate.queryForObject("""
				insert into refunds (id,payment_id,idempotency_key,status,created_at)
				values (gen_random_uuid(),?,gen_random_uuid(),'PENDING',now()-interval '2 minutes') returning id
				""", UUID.class, original);
		when(walletPostingService.reconcile(oldest)).thenThrow(new IllegalStateException());

		reconciliationJob.run();
		verify(walletPostingService).reconcile(oldest);
		verify(walletPostingService).reconcile(next);
		verify(refundService).reconcile(refundId);
		verifyNoMoreInteractions(walletPostingService, refundService);

		reconciliationJob.run();
		verify(walletPostingService).reconcile(later);
		verifyNoMoreInteractions(walletPostingService, refundService);
	}
}
