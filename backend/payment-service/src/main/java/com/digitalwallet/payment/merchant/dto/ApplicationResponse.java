package com.digitalwallet.payment.merchant.dto;

import java.time.Instant;
import java.util.UUID;

import com.digitalwallet.payment.merchant.enums.ApplicationStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApplicationResponse(UUID id, String businessName, String businessDescription,
		ApplicationStatus status, Instant createdAt, String rejectionReason, String merchantCode) {
}
