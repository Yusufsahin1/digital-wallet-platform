package com.digitalwallet.payment.payment.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentResponse(UUID id, String merchantCode, BigDecimal amount, String currency,
		PaymentStatus status, String failureReason, Instant createdAt, Instant updatedAt) {

	public static PaymentResponse from(Payment payment, String merchantCode) {
		return new PaymentResponse(payment.getId(), merchantCode, payment.getAmount(), payment.getCurrency(),
				payment.getStatus(), payment.getFailureReason(), payment.getCreatedAt(), payment.getUpdatedAt());
	}
}
