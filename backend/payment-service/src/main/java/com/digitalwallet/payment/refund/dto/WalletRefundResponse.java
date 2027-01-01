package com.digitalwallet.payment.refund.dto;

import java.util.UUID;

import com.digitalwallet.payment.refund.enums.RefundStatus;

public record WalletRefundResponse(UUID refundId, UUID transactionId, RefundStatus status, String failureReason) {

	public void validateFor(UUID expectedRefundId) {
		boolean valid = expectedRefundId.equals(refundId) && status != null && switch (status) {
			case COMPLETED -> transactionId != null && failureReason == null;
			case FAILED -> transactionId == null && failureReason != null
					&& failureReason.matches("[A-Z][A-Z0-9_]{0,99}");
			case PENDING -> false;
		};
		if (!valid) {
			throw new IllegalStateException("Invalid Wallet refund result");
		}
	}
}
