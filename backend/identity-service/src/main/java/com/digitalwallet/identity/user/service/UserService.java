package com.digitalwallet.identity.user.service;

import java.util.UUID;

import com.digitalwallet.identity.user.dto.UserProfileResponse;
import com.digitalwallet.identity.user.enums.UserStatus;
import com.digitalwallet.identity.user.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class UserService {

	private final UserRepository userRepository;

	public UserService(UserRepository userRepository) {
		this.userRepository = userRepository;
	}

	public UserProfileResponse getProfile(UUID userId) {
		return userRepository.findById(userId)
				.filter(user -> user.getStatus() == UserStatus.ACTIVE)
				.map(UserProfileResponse::from)
				.orElseThrow(() -> new AccessDeniedException("Profile unavailable"));
	}
}
