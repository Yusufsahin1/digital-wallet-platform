package com.digitalwallet.identity.user.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.identity.user.entity.User;
import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, UUID> {

	Optional<User> findByEmail(String normalizedEmail);

	Optional<LoginDetails> findLoginDetailsByEmail(String normalizedEmail);

	interface LoginDetails {
		UUID getId();

		String getPasswordHash();

		UserRole getRole();

		UserStatus getStatus();
	}

	boolean existsByEmail(String normalizedEmail);
}
