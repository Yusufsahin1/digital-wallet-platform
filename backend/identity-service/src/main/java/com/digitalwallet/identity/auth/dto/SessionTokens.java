package com.digitalwallet.identity.auth.dto;

import java.time.Instant;

public record SessionTokens(LoginResponse response, String refreshToken, Instant expiresAt) {

	@Override
	public String toString() {
		return "SessionTokens[redacted]";
	}
}
