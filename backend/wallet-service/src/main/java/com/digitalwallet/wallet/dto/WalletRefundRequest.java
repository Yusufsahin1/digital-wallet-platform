package com.digitalwallet.wallet.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record WalletRefundRequest(@NotNull UUID refundId, @NotNull UUID paymentId) {
}
