package com.digitalwallet.wallet.dto;

import java.util.UUID;

import com.digitalwallet.wallet.entity.PaymentOperation;
import com.digitalwallet.wallet.enums.PaymentFailure;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WalletPaymentResult(UUID paymentId, UUID transactionId, String status, PaymentFailure failureReason) {

	public static WalletPaymentResult from(PaymentOperation operation) {
		return new WalletPaymentResult(operation.getPaymentId(), operation.getTransactionId(),
				operation.getTransactionId() == null ? "FAILED" : "COMPLETED", operation.getFailureReason());
	}
}
