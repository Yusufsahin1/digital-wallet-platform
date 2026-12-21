package com.digitalwallet.identity.auth.dto;

import java.util.UUID;

import com.digitalwallet.identity.user.entity.User;
import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;

public record RegistrationResponse(UUID id, String email, UserRole role, UserStatus status) {

	public static RegistrationResponse from(User user) {
		return new RegistrationResponse(user.getId(), user.getEmail(), user.getRole(), user.getStatus());
	}
}
