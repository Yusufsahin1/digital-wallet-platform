package com.digitalwallet.identity.auth.controller;

import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.UUID;

import com.digitalwallet.identity.auth.dto.LoginResponse;
import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.service.RegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@Transactional
class LoginControllerIT {

	@Autowired
	private RegistrationService registrationService;

	@Autowired
	private ObjectMapper objectMapper;

	private MockMvc mockMvc;
	private final String email = UUID.randomUUID() + "@example.test";
	private final String password = "login integration passphrase";

	@BeforeEach
	void setUp(@Autowired WebApplicationContext context) {
		mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
	}

	@Test
	void issuesSignedShortLivedCustomerToken(@Autowired KeyPair signingKeys) throws Exception {
		var customer = registrationService.register(new RegistrationRequest(email, password));
		var response = login(credentials(password))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.tokenType").value("Bearer"))
				.andExpect(jsonPath("$.expiresIn").value(900))
				.andReturn().getResponse();
		var body = objectMapper.readValue(response.getContentAsByteArray(), LoginResponse.class);
		assertThat(body.toString()).doesNotContain(body.accessToken());

		var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) signingKeys.getPublic()).build();
		var jwt = decoder.decode(body.accessToken());
		assertThat(jwt.getHeaders().get("alg")).isEqualTo("RS256");
		assertThat(jwt.getSubject()).isEqualTo(customer.id().toString());
		assertThat(jwt.getClaimAsString("role")).isEqualTo("CUSTOMER");
		assertThat(jwt.getClaimAsString("iss")).isEqualTo("identity-service");
		assertThat(jwt.getAudience()).containsExactly("digital-wallet-api");
		assertThat(jwt.getId()).isNotBlank();
		assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
		assertThat(jwt.getClaims()).containsOnlyKeys("iss", "aud", "sub", "iat", "exp", "jti", "role");
	}

	@Test
	void rejectsUnknownAccountAndIncorrectPasswordWithSameError() throws Exception {
		expectUnauthorized(password);
		registrationService.register(new RegistrationRequest(email, password));
		expectUnauthorized("incorrect");
	}

	@Test
	void rejectsInvalidAndUnexpectedFields() throws Exception {
		login("{}").andExpect(status().isBadRequest());
		login("""
				{"email":"%s","password":"%s","role":"ADMIN"}
				""".formatted(email, password)).andExpect(status().isBadRequest());
	}

	private void expectUnauthorized(String suppliedPassword) throws Exception {
		login(credentials(suppliedPassword))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.detail").value("Invalid email or password"))
				.andExpect(jsonPath("$.accessToken").doesNotExist());
	}

	private String credentials(String suppliedPassword) {
		return """
				{"email":"%s","password":"%s"}
				""".formatted(email, suppliedPassword);
	}

	private ResultActions login(String body) throws Exception {
		return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
