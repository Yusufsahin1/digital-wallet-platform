package com.digitalwallet.identity.auth.dto;

public record LoginResponse(String accessToken, String tokenType, long expiresIn) {

	@Override
	public String toString() {
		return "LoginResponse[redacted]";
	}
}
