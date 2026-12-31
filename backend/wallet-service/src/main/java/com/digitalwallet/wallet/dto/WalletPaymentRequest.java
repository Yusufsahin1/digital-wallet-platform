package com.digitalwallet.wallet.dto;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record WalletPaymentRequest(
		@NotNull UUID paymentId,
		@NotNull UUID customerId,
		@NotNull UUID merchantUserId,
		@NotNull BigDecimal amount,
		@NotNull @Pattern(regexp = "TRY") String currency
) {
}
