package com.digitalwallet.identity.auth.service;

import java.util.Locale;
import java.util.UUID;

import com.digitalwallet.identity.auth.dto.LoginRequest;
import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@Transactional
class LoginServiceIT {

	@Autowired
	private LoginService loginService;

	@Autowired
	private RegistrationService registrationService;

	@Autowired
	private JdbcTemplate jdbc;

	private final String email = UUID.randomUUID() + "@example.test";
	private final String password = "  login test passphrase  ";

	@Test
	void authenticatesByNormalizedEmailAndReturnsOnlyIdentityAndAuthorities() {
		var customer = registrationService.register(new RegistrationRequest(email, password));
		var request = new LoginRequest(" " + email.toUpperCase(Locale.ROOT) + " ", password);
		var authentication = loginService.authenticate(request);

		assertThat(authentication.isAuthenticated()).isTrue();
		assertThat(authentication.getPrincipal()).isEqualTo(customer.id().toString());
		assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
				.containsExactlyInAnyOrder("ROLE_CUSTOMER", "FACTOR_PASSWORD");
		assertThat(authentication.getCredentials()).isNull();
		assertThat(request.toString()).doesNotContain(email, password);
	}

	@Test
	void rejectsUnknownEmail() {
		assertLoginRejected(password);
	}

	@Test
	void rejectsIncorrectPasswordIncludingChangesToWhitespace() {
		registrationService.register(new RegistrationRequest(email, password));
		assertLoginRejected(password.strip());
	}

	@Test
	void rejectsSuspendedCustomerEvenWithCorrectPassword() {
		var customer = registrationService.register(new RegistrationRequest(email, password));
		jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", customer.id());
		assertLoginRejected(password);
	}

	@Test
	void rejectsAdditionalBytesBeyondTheBcryptLimit() {
		String boundary = "ü".repeat(36);
		registrationService.register(new RegistrationRequest(email, boundary));
		assertThat(loginService.authenticate(new LoginRequest(email, boundary)).isAuthenticated()).isTrue();
		assertLoginRejected(boundary + "x");
	}

	@Test
	void validatesLoginFields() {
		assertThatThrownBy(() -> loginService.authenticate(new LoginRequest("invalid", null)))
				.isInstanceOf(ConstraintViolationException.class);
	}

	private void assertLoginRejected(String suppliedPassword) {
		assertThatThrownBy(() -> loginService.authenticate(new LoginRequest(email, suppliedPassword)))
				.isExactlyInstanceOf(BadCredentialsException.class)
				.hasMessage("Invalid email or password");
	}
}
