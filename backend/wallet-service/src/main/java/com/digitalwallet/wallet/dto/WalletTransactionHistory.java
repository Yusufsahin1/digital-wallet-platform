package com.digitalwallet.wallet.dto;

import java.util.List;

public record WalletTransactionHistory(List<WalletTransactionItem> items, int page, int size, boolean hasNext) {
}
