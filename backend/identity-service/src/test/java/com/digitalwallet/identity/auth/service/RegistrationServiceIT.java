package com.digitalwallet.identity.auth.service;

import java.util.UUID;

import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.exception.EmailAlreadyRegisteredException;
import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;
import com.digitalwallet.identity.user.repository.UserRepository;
import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@Transactional
class RegistrationServiceIT {

	@Autowired
	private RegistrationService registration;

	@Autowired
	private PasswordEncoder encoder;

	@Autowired
	private JdbcTemplate jdbc;

	@MockitoSpyBean
	private UserRepository users;

	private final String localPart = UUID.randomUUID().toString();
	private final String email = localPart + "@example.test";
	private final String password = "  registration test passphrase  ";

	@Test
	void registersAnActiveCustomerWithABcryptHash() {
		var request = new RegistrationRequest(" " + localPart + "@EXAMPLE.TEST ", password);
		var response = registration.register(request);

		assertThat(response.email()).isEqualTo(email);
		assertThat(response.role()).isEqualTo(UserRole.CUSTOMER);
		assertThat(response.status()).isEqualTo(UserStatus.ACTIVE);
		String storedHash = jdbc.queryForObject(
				"SELECT password_hash FROM users WHERE id = ?", String.class, response.id());
		assertThat(storedHash).startsWith("$2");
		assertThat(encoder.matches(password, storedHash)).isTrue();
		assertThat(encoder.matches(password.strip(), storedHash)).isFalse();
	}

	@Test
	void rejectsAnExistingEmailAfterNormalization() {
		registration.register(new RegistrationRequest(email, password));
		var duplicate = new RegistrationRequest(" " + localPart + "@EXAMPLE.TEST ", password);

		assertThatThrownBy(() -> registration.register(duplicate))
				.isInstanceOf(EmailAlreadyRegisteredException.class);
	}

	@Test
	void translatesTheDatabaseConflictWhenTheEmailCheckIsStale() {
		var request = new RegistrationRequest(email, password);
		registration.register(request);
		doReturn(false).when(users).existsByEmail(email);

		assertThatThrownBy(() -> registration.register(request))
				.isInstanceOf(EmailAlreadyRegisteredException.class);
	}

	@Test
	void rejectsInvalidInputBeforePersistence() {
		var request = new RegistrationRequest(email, "short");

		assertThatThrownBy(() -> registration.register(request))
				.isInstanceOf(ConstraintViolationException.class);
		assertThat(users.existsByEmail(email)).isFalse();
	}
}
