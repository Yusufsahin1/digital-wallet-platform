package com.digitalwallet.wallet.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

public record WalletTransactionRequest(
		@NotNull @DecimalMin("1.00") @DecimalMax("50000.00") @Digits(integer = 5, fraction = 2) BigDecimal amount
) {
	public WalletTransactionRequest {
		// Accept 100.500 as 100.50 without rounding fractional kuruş.
		if (amount != null) {
			amount = amount.stripTrailingZeros();
		}
	}
}
