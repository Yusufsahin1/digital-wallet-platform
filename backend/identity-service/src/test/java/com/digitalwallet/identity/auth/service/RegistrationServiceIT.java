package com.digitalwallet.identity.auth.service;

import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.exception.EmailAlreadyRegisteredException;
import com.digitalwallet.identity.config.AdminBootstrap;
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
import org.springframework.transaction.annotation.Propagation;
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
	void bootstrapIsOptionalAndRequiresValidCredentials() {
		new AdminBootstrap(registration, "", "").run(null);
		for (String[] input : new String[][]{{email, ""}, {"", password}, {email, "short"}, {"invalid", password}}) {
			assertThatThrownBy(() -> new AdminBootstrap(registration, input[0], input[1]).run(null))
					.isInstanceOf(ConstraintViolationException.class);
		}
		assertThat(users.existsByRole(UserRole.ADMIN)).isFalse();
	}

	@Test
	void bootstrapPreservesTheFirstAdminAndPassword() {
		new AdminBootstrap(registration, " " + localPart + "@EXAMPLE.TEST ", password).run(null);
		new AdminBootstrap(registration, email, "another test passphrase").run(null);
		new AdminBootstrap(registration, "other-" + email, password).run(null);
		var admin = users.findLoginDetailsByEmail(email).orElseThrow();
		assertThat(admin.getRole()).isEqualTo(UserRole.ADMIN);
		assertThat(admin.getStatus()).isEqualTo(UserStatus.ACTIVE);
		assertThat(encoder.matches(password, admin.getPasswordHash())).isTrue();
		assertThat(users.existsByEmail("other-" + email)).isFalse();
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void simultaneousStartsCreateOnlyOneAdmin() throws Exception {
		String other = "other-" + email;
		var start = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var first = executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				registration.provisionAdmin(new RegistrationRequest(email, password));
				return null;
			});
			var second = executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				registration.provisionAdmin(new RegistrationRequest(other, password));
				return null;
			});
			first.get(20, TimeUnit.SECONDS);
			second.get(20, TimeUnit.SECONDS);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE role = 'ADMIN' AND email IN (?, ?)",
					Integer.class, email, other)).isOne();
		} finally {
			jdbc.update("DELETE FROM users WHERE role = 'ADMIN' AND email IN (?, ?)", email, other);
		}
	}

	@Test
	void bootstrapNeverPromotesExistingAccounts() {
		registration.register(new RegistrationRequest(email, password));
		registration.registerMerchant(new RegistrationRequest("merchant-" + email, password));
		for (String address : new String[]{email, "merchant-" + email}) {
			assertThatThrownBy(() -> new AdminBootstrap(registration, address, password).run(null))
					.isInstanceOf(IllegalStateException.class);
		}
		assertThat(users.existsByRole(UserRole.ADMIN)).isFalse();
	}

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
