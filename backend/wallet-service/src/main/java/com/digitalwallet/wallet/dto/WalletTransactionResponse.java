package com.digitalwallet.wallet.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.enums.TransactionType;

public record WalletTransactionResponse(UUID transactionId, TransactionType transactionType,
		BigDecimal amount, BigDecimal balanceAfter, String currency) {
}
