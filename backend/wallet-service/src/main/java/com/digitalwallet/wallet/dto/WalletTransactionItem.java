package com.digitalwallet.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.enums.TransactionType;

public record WalletTransactionItem(UUID transactionId, TransactionType transactionType,
		BigDecimal amount, String currency, Instant createdAt) {
}
