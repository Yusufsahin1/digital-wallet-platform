package com.digitalwallet.identity.user.entity;

import java.util.UUID;

import com.digitalwallet.identity.user.enums.UserRole;
import com.digitalwallet.identity.user.enums.UserStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@Transactional
class UserPersistenceIT {

	@PersistenceContext
	private EntityManager entityManager;

	@Test
	void persistsAndReloadsCustomerFromPostgres() {
		String localPart = UUID.randomUUID().toString();
		User customer = User.createCustomer("  " + localPart + "@EXAMPLE.TEST  ", "fixture-hash");
		entityManager.persist(customer);
		entityManager.flush();
		entityManager.clear();

		User stored = entityManager.find(User.class, customer.getId());

		assertThat(stored.getId()).isNotNull();
		assertThat(stored.getEmail()).isEqualTo(localPart + "@example.test");
		assertThat(stored.getRole()).isEqualTo(UserRole.CUSTOMER);
		assertThat(stored.getStatus()).isEqualTo(UserStatus.ACTIVE);
		assertThat(stored.getCreatedAt()).isNotNull();
		assertThat(stored.getUpdatedAt()).isNotNull();
		Object[] columns = (Object[]) entityManager.createNativeQuery(
				"SELECT password_hash, role, status FROM users WHERE id = :id")
				.setParameter("id", stored.getId())
				.getSingleResult();
		assertThat(columns).containsExactly("fixture-hash", "CUSTOMER", "ACTIVE");
	}
}
