package com.digitalwallet.payment.merchant.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ApplicationRequest(
		@NotBlank @Size(max = 150) String businessName,
		@NotBlank @Size(max = 500) String businessDescription
) {
	public ApplicationRequest {
		if (businessName != null) businessName = businessName.strip();
		if (businessDescription != null) businessDescription = businessDescription.strip();
	}
}
