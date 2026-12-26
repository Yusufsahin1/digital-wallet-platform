package com.digitalwallet.wallet.ledger;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.entity.LedgerEntry;
import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerAmountTest {

	@Test
	void rejectsFractionalKurus() {
		BigDecimal amount = new BigDecimal("10.555");
		assertThatThrownBy(() -> LedgerTransaction.create(TransactionType.DEPOSIT, amount))
				.isInstanceOf(ArithmeticException.class);
		assertThatThrownBy(() -> LedgerEntry.create(UUID.randomUUID(), UUID.randomUUID(), amount))
				.isInstanceOf(ArithmeticException.class);
	}

	@Test
	void requiresPositiveTransactionAndNonzeroEntry() {
		assertThatThrownBy(() -> LedgerTransaction.create(TransactionType.DEPOSIT, BigDecimal.TEN.negate()))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> LedgerEntry.create(UUID.randomUUID(), UUID.randomUUID(), BigDecimal.ZERO))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
