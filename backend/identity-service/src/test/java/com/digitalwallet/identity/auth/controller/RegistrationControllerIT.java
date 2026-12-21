package com.digitalwallet.identity.auth.controller;

import java.util.UUID;

import com.digitalwallet.identity.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@Transactional
class RegistrationControllerIT {

	private MockMvc mockMvc;
	private final String localPart = UUID.randomUUID().toString();

	@BeforeEach
	void setUp(@Autowired WebApplicationContext context) {
		mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
	}

	@Test
	void returnsOnlyPublicCustomerDetails() throws Exception {
		register("""
				{"email":" %s@EXAMPLE.TEST ", "password":"registration test passphrase"}
				""".formatted(localPart))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").isNotEmpty())
				.andExpect(jsonPath("$.email").value(localPart + "@example.test"))
				.andExpect(jsonPath("$.role").value("CUSTOMER"))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.password").doesNotExist())
				.andExpect(jsonPath("$.passwordHash").doesNotExist());
	}

	@ParameterizedTest
	@ValueSource(strings = {"role", "nickname"})
	void rejectsUnknownFieldsWithoutCreatingAnAccount(String field, @Autowired UserRepository userRepository)
			throws Exception {
		String email = localPart + "@example.test";
		register("""
				{"email":"%s", "password":"registration test passphrase", "%s":"ADMIN"}
				""".formatted(email, field))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("Provide a JSON object containing only email and password."))
				.andExpect(content().string(not(containsString("ADMIN"))));
		assertThat(userRepository.existsByEmail(email)).isFalse();
	}

	@Test
	void reportsInvalidFieldsWithoutEchoingValues() throws Exception {
		register("""
				{"email":"bad-address", "password":"too-short"}
				""")
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.fields", contains("email", "password")))
				.andExpect(content().string(not(containsString("too-short"))))
				.andExpect(content().string(not(containsString("bad-address"))));
	}

	@Test
	void rejectsMalformedJson() throws Exception {
		register("{")
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("Provide a JSON object containing only email and password."));
	}

	@Test
	void returnsConflictForDuplicateEmail() throws Exception {
		String body = """
				{"email":"%s@example.test", "password":"registration test passphrase"}
				""".formatted(localPart);
		register(body).andExpect(status().isCreated());
		register(body)
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("Email is already registered."))
				.andExpect(content().string(not(containsString(localPart))));
	}

	private ResultActions register(String body) throws Exception {
		return mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
