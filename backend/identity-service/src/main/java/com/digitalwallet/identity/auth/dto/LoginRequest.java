package com.digitalwallet.identity.auth.dto;

import com.digitalwallet.identity.user.entity.User;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
		@NotBlank @Email @Size(max = 254) String email,
		@NotBlank String password
) {
	public LoginRequest {
		if (email != null) {
			email = User.normalizeEmail(email);
		}
	}

	@JsonAnySetter
	void rejectUnknownField(String name, Object value) {
		throw new IllegalArgumentException("Unexpected login field");
	}

	@Override
	public String toString() {
		return "LoginRequest[redacted]";
	}
}
