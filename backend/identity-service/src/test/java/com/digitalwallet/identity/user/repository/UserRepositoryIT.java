package com.digitalwallet.identity.user.repository;

import java.util.UUID;

import com.digitalwallet.identity.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@Transactional
class UserRepositoryIT {

	@Autowired
	private UserRepository users;

	@PersistenceContext
	private EntityManager entityManager;

	@Test
	void findsOnlyTheCustomerWithTheRequestedEmail() {
		String email = UUID.randomUUID() + "@example.test";
		User customer = users.saveAndFlush(User.createCustomer(email, "fixture-hash"));
		entityManager.clear();

		String lookup = User.normalizeEmail("  " + email.toUpperCase(java.util.Locale.ROOT) + "  ");
		assertThat(users.existsByEmail(lookup)).isTrue();
		assertThat(users.findByEmail(lookup).map(User::getId)).contains(customer.getId());

		String missing = UUID.randomUUID() + "@example.test";
		assertThat(users.existsByEmail(missing)).isFalse();
		assertThat(users.findByEmail(missing)).isEmpty();
	}

	@Test
	void rejectsDuplicateEmailAfterNormalization() {
		String localPart = UUID.randomUUID().toString();
		users.saveAndFlush(User.createCustomer(localPart + "@example.test", "fixture-hash"));
		User duplicate = User.createCustomer(" " + localPart + "@EXAMPLE.TEST ", "fixture-hash");

		assertThatThrownBy(() -> users.saveAndFlush(duplicate))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasStackTraceContaining("users_email_unique");
	}
}
