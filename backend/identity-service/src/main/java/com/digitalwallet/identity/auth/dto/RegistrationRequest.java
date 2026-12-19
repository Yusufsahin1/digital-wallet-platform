package com.digitalwallet.identity.auth.dto;

import com.digitalwallet.identity.auth.validation.ValidPassword;
import com.digitalwallet.identity.user.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegistrationRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank @ValidPassword String password
) {
	public RegistrationRequest {
		if (email != null) {
			email = User.normalizeEmail(email);
		}
	}

	@Override
	public String toString() {
		return "RegistrationRequest[redacted]";
	}
}
