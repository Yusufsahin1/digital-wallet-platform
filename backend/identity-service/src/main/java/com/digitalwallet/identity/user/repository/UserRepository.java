package com.digitalwallet.identity.user.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.identity.user.entity.User;
import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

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

	boolean existsByRole(UserRole role);

	// Serialize first-admin provisioning across Identity instances, even when users is empty.
	@Query(value = "SELECT 1 FROM pg_advisory_xact_lock(621, 1)", nativeQuery = true)
	int lockAdminBootstrap();
}
