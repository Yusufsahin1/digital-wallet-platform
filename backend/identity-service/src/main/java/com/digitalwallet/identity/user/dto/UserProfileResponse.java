package com.digitalwallet.identity.user.dto;

import java.util.UUID;

import com.digitalwallet.identity.user.entity.User;
import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;

public record UserProfileResponse(UUID id, String email, UserRole role, UserStatus status) {

	public static UserProfileResponse from(User user) {
		return new UserProfileResponse(user.getId(), user.getEmail(), user.getRole(), user.getStatus());
	}
}
