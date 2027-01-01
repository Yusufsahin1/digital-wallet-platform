package com.digitalwallet.payment.payment.dto;

import java.util.UUID;

public record WalletPaymentResponse(UUID paymentId, UUID transactionId, Status status, String failureReason) {

	public enum Status {
		COMPLETED, FAILED
	}

	public void validateFor(UUID expectedPaymentId) {
		boolean valid = expectedPaymentId.equals(paymentId) && status != null && switch (status) {
			case COMPLETED -> transactionId != null && failureReason == null;
			case FAILED -> transactionId == null && failureReason != null
					&& failureReason.matches("[A-Z][A-Z0-9_]{0,99}");
		};
		if (!valid) {
			throw new IllegalStateException("Invalid Wallet payment result");
		}
	}
}
