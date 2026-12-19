package com.digitalwallet.identity.auth.dto;

import java.util.UUID;

import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;

public record RegistrationResponse(UUID id, String email, UserRole role, UserStatus status) {
}
