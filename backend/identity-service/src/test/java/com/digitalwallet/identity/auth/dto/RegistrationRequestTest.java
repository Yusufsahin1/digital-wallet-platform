package com.digitalwallet.identity.auth.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class RegistrationRequestTest {

	private static final ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
	private static final Validator validator = factory.getValidator();
	private static final String EMAIL = "account@example.test";
	private static final String PASSWORD = "a".repeat(15);

	@AfterAll
	static void closeFactory() {
		factory.close();
	}

	@Test
	void normalizesOnlyTheEmailAndRedactsRequestText() {
		String password = "  a sample passphrase  ";
		var request = new RegistrationRequest("  ACCOUNT@EXAMPLE.TEST  ", password);

		assertThat(validator.validate(request)).isEmpty();
		assertThat(request.email()).isEqualTo(EMAIL);
		assertThat(request.password()).isEqualTo(password);
		assertThat(request.toString()).doesNotContain(password, EMAIL);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"  ", "missing-domain@", "invalid", "a b@example.test"})
	void rejectsInvalidEmail(String email) {
		assertThat(validator.validate(new RegistrationRequest(email, PASSWORD)))
				.extracting(error -> error.getPropertyPath().toString()).containsOnly("email");
	}

	@Test
	void enforcesEmailColumnLength() {
		String email = "a".repeat(64) + "@" + ("b".repeat(61) + ".").repeat(3) + "com";
		assertThat(email).hasSize(254);
		assertThat(validator.validate(new RegistrationRequest(email, PASSWORD))).isEmpty();
		assertThat(validator.validate(new RegistrationRequest(email + "x", PASSWORD))).isNotEmpty();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"                ", "12345678901234"})
	void rejectsMissingOrShortPasswords(String password) {
		assertThat(validator.validate(new RegistrationRequest(EMAIL, password)))
				.extracting(error -> error.getPropertyPath().toString()).containsOnly("password");
	}

	@Test
	void countsUnicodeCodePointsForMinimumLength() {
		assertThat(validator.validate(new RegistrationRequest(EMAIL, "🙂".repeat(14)))).isNotEmpty();
		assertThat(validator.validate(new RegistrationRequest(EMAIL, "🙂".repeat(15)))).isEmpty();
		assertThat(validator.validate(new RegistrationRequest(EMAIL, PASSWORD))).isEmpty();
	}

	@Test
	void enforcesBcryptLimitInUtf8Bytes() {
		String limit = "ş".repeat(36);
		assertThat(validator.validate(new RegistrationRequest(EMAIL, limit))).isEmpty();
		assertThat(validator.validate(new RegistrationRequest(EMAIL, limit + "a"))).isNotEmpty();
	}
}
