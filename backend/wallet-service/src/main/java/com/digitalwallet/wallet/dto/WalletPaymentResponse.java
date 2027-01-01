package com.digitalwallet.wallet.dto;

import java.util.UUID;

import com.digitalwallet.wallet.entity.PaymentOperation;
import com.digitalwallet.wallet.enums.PaymentFailure;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WalletPaymentResponse(UUID paymentId, UUID transactionId, String status, PaymentFailure failureReason) {

	public static WalletPaymentResponse from(PaymentOperation operation) {
		return new WalletPaymentResponse(operation.getPaymentId(), operation.getTransactionId(),
				operation.getTransactionId() == null ? "FAILED" : "COMPLETED", operation.getFailureReason());
	}
}
