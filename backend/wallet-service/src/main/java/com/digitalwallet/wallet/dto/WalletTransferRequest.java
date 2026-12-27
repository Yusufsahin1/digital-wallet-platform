package com.digitalwallet.wallet.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record WalletTransferRequest(
		@NotNull @Pattern(regexp = "[0-9]{12}") String recipientWalletNumber,
		@NotNull @DecimalMin("0.01") @DecimalMax("25000.00") @Digits(integer = 5, fraction = 2) BigDecimal amount
) {
	public WalletTransferRequest {
		if (amount != null) {
			amount = amount.stripTrailingZeros();
		}
	}
}
