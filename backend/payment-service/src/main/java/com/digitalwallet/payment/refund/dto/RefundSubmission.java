package com.digitalwallet.payment.refund.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.refund.entity.Refund;
import com.digitalwallet.payment.refund.enums.RefundStatus;

public record RefundSubmission(UUID id, UUID paymentId, BigDecimal amount, String currency,
		RefundStatus status, String failureReason, boolean created) {

	public static RefundSubmission from(Refund refund, Payment payment, boolean created) {
		return new RefundSubmission(refund.getId(), refund.getPaymentId(), payment.getAmount(),
				payment.getCurrency(), refund.getStatus(), refund.getFailureReason(), created);
	}
}
