package com.digitalwallet.payment;

import com.digitalwallet.payment.merchant.repository.MerchantApplicationRepository;
import com.digitalwallet.payment.merchant.service.MerchantReviewService;
import com.digitalwallet.payment.payment.service.PaymentSubmissionService;
import com.digitalwallet.payment.payment.service.WalletPostingService;
import com.digitalwallet.payment.reconciliation.repository.ReconciliationRepository;
import com.digitalwallet.payment.refund.service.RefundService;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
@ImportAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
class PaymentServiceApplicationTests {

	@MockitoBean
	private MerchantApplicationRepository merchantApplicationRepository;

	@MockitoBean
	private MerchantReviewService merchantReviewService;

	@MockitoBean
	private WalletPostingService walletPostingService;

	@MockitoBean
	private PaymentSubmissionService paymentSubmissionService;

	@MockitoBean
	private ReconciliationRepository reconciliationRepository;

	@MockitoBean
	private RefundService refundService;

	@Test
	void contextLoads() {
	}

}
