package com.digitalwallet.identity.auth.service;

import java.util.function.BiFunction;

import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.dto.RegistrationResponse;
import com.digitalwallet.identity.auth.exception.EmailAlreadyRegisteredException;
import com.digitalwallet.identity.user.entity.User;
import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.repository.UserRepository;
import jakarta.validation.Valid;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class RegistrationService {

	private final UserRepository userRepository;
	private final PasswordEncoder passwordEncoder;

	public RegistrationService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
		this.userRepository = userRepository;
		this.passwordEncoder = passwordEncoder;
	}

	public RegistrationResponse register(@Valid RegistrationRequest request) {
		return register(request, User::createCustomer);
	}

	public RegistrationResponse registerMerchant(@Valid RegistrationRequest request) {
		return register(request, User::createMerchant);
	}

	@Transactional
	public void provisionAdmin(@Valid RegistrationRequest request) {
		userRepository.lockAdminBootstrap();
		var existing = userRepository.findByEmail(request.email());
		if (existing.isPresent() && existing.get().getRole() != UserRole.ADMIN) {
			throw new IllegalStateException("Admin email belongs to a non-admin account");
		}
		if (!userRepository.existsByRole(UserRole.ADMIN)) {
			register(request, User::createAdmin);
		}
	}

	private RegistrationResponse register(RegistrationRequest request, BiFunction<String, String, User> createUser) {
		if (userRepository.existsByEmail(request.email())) {
			throw new EmailAlreadyRegisteredException();
		}

		String hash = passwordEncoder.encode(request.password());
		User user = createUser.apply(request.email(), hash);
		try {
			return RegistrationResponse.from(userRepository.saveAndFlush(user));
		} catch (DataIntegrityViolationException exception) {
			// Concurrent registrations can both pass the initial email check.
			if (exception.getCause() instanceof ConstraintViolationException violation
					&& "users_email_unique".equals(violation.getConstraintName())) {
				throw new EmailAlreadyRegisteredException();
			}
			throw exception;
		}
	}
}
