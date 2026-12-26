package com.digitalwallet.wallet;

import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.service.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ImportAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
class WalletServiceApplicationTests {

	@MockitoBean
	private WalletService walletService;

	@MockitoBean
	private LedgerService ledgerService;

	@Test
	void contextLoads() {
	}

}
