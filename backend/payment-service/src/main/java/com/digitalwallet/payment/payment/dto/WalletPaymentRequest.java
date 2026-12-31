package com.digitalwallet.payment.payment.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record WalletPaymentRequest(UUID paymentId, UUID customerId, UUID merchantUserId,
		BigDecimal amount, String currency) {
}
