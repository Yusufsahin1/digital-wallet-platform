package com.digitalwallet.payment.payment.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PaymentRequest(
		@NotNull @Pattern(regexp = "MRC-[0-9]{8}") String merchantCode,
		@NotNull @DecimalMin("0.01") @DecimalMax("50000.00") BigDecimal amount
) {
}
