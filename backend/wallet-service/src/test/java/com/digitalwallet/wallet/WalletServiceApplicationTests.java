package com.digitalwallet.wallet;

import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.outbox.repository.OutboxEventRepository;
import com.digitalwallet.wallet.service.WalletPaymentService;
import com.digitalwallet.wallet.service.WalletRefundService;
import com.digitalwallet.wallet.service.WalletService;
import com.digitalwallet.wallet.service.WalletTransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ImportAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
class WalletServiceApplicationTests {

	@MockitoBean
	private WalletPaymentService walletPaymentService;

	@MockitoBean
	private WalletRefundService walletRefundService;

	@MockitoBean
	private WalletService walletService;

	@MockitoBean
	private WalletTransactionService walletTransactionService;

	@MockitoBean
	private LedgerService ledgerService;

	@MockitoBean
	private OutboxEventRepository outboxEventRepository;

	@Test
	void contextLoads() {
	}

}
