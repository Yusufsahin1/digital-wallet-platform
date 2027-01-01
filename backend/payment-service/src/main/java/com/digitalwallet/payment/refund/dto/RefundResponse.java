package com.digitalwallet.payment.refund.dto;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.payment.refund.enums.RefundStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RefundResponse(UUID id, UUID paymentId, BigDecimal amount, String currency,
		RefundStatus status, String failureReason) {

	public static RefundResponse from(RefundSubmission submission) {
		return new RefundResponse(submission.id(), submission.paymentId(), submission.amount(), submission.currency(),
				submission.status(), submission.failureReason());
	}
}
