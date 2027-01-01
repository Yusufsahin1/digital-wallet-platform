package com.digitalwallet.wallet.dto;

import java.util.UUID;

import com.digitalwallet.wallet.entity.RefundOperation;
import com.digitalwallet.wallet.enums.PaymentFailure;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WalletRefundResponse(UUID refundId, UUID transactionId, String status, PaymentFailure failureReason) {

	public static WalletRefundResponse from(RefundOperation operation) {
		return new WalletRefundResponse(operation.getRefundId(), operation.getTransactionId(),
				operation.getTransactionId() == null ? "FAILED" : "COMPLETED", operation.getFailureReason());
	}
}
