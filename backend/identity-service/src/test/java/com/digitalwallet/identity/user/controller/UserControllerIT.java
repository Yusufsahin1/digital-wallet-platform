package com.digitalwallet.identity.user.controller;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.digitalwallet.identity.auth.dto.LoginRequest;
import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.service.LoginService;
import com.digitalwallet.identity.auth.service.RegistrationService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@AutoConfigureMockMvc
@Transactional
class UserControllerIT {

	private static final String ME = "/api/v1/users/me";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private RegistrationService registrationService;

	@Autowired
	private LoginService loginService;

	@Autowired
	private JwtEncoder jwtEncoder;

	private final String email = UUID.randomUUID() + "@example.test";
	private final String password = "profile test passphrase";

	@Test
	void returnsOnlyTheAuthenticatedProfileAndRejectsRefreshTokens() throws Exception {
		var user = registrationService.register(new RegistrationRequest(email, password));
		var tokens = loginService.login(new LoginRequest(email, password));
		mockMvc.perform(get(ME).param("id", UUID.randomUUID().toString())
						.header("Authorization", "Bearer " + tokens.response().accessToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(user.id().toString()))
				.andExpect(jsonPath("$.email").value(email))
				.andExpect(jsonPath("$.role").value("CUSTOMER"))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.passwordHash").doesNotExist());
		profile(tokens.refreshToken()).andExpect(status().isUnauthorized());
	}

	@Test
	void deniesSuspendedAccountWithPreviouslyIssuedToken(@Autowired JdbcTemplate jdbc,
			@Autowired EntityManager entityManager) throws Exception {
		var user = registrationService.register(new RegistrationRequest(email, password));
		var tokens = loginService.login(new LoginRequest(email, password));
		entityManager.flush();
		entityManager.clear();
		jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", user.id());
		profile(tokens.response().accessToken()).andExpect(status().isForbidden());
	}

	@Test
	void requiresBearerAuthentication() throws Exception {
		mockMvc.perform(get(ME)).andExpect(status().isUnauthorized())
				.andExpect(header().string("WWW-Authenticate", startsWith("Bearer")));
		profile("invalid").andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsInvalidClaimsEvenWithTrustedSignature() throws Exception {
		profile(signed(c -> c.issuer("untrusted"))).andExpect(status().isUnauthorized());
		profile(signed(c -> c.audience(List.of("other")))).andExpect(status().isUnauthorized());
		profile(signed(c -> c.subject("invalid"))).andExpect(status().isUnauthorized());
		profile(signed(c -> c.claim("token_use", "refresh"))).andExpect(status().isUnauthorized());
		profile(signed(c -> c.expiresAt(Instant.now().minusSeconds(1)))).andExpect(status().isUnauthorized());
		profile(signed(c -> c.claims(map -> map.remove("exp")))).andExpect(status().isUnauthorized());
	}

	@Test
	void deniesUnrecognizedRolesAndUnlistedPaths() throws Exception {
		var user = registrationService.register(new RegistrationRequest(email, password));
		profile(signed(c -> c.subject(user.id().toString()).claim("role", "GUEST")))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + signed(c -> c.subject(user.id().toString()))))
				.andExpect(status().isForbidden());
	}

	@Test
	void allowsTheComposeHealthProbe() throws Exception {
		mockMvc.perform(options("/api/v1/auth/register/customer")).andExpect(status().isOk());
	}

	private ResultActions profile(String token) throws Exception {
		return mockMvc.perform(get(ME).header("Authorization", "Bearer " + token));
	}

	private String signed(Consumer<JwtClaimsSet.Builder> change) {
		var claims = JwtClaimsSet.builder().issuer("identity-service").audience(List.of("digital-wallet-api"))
				.subject(UUID.randomUUID().toString()).claim("role", "CUSTOMER")
				.issuedAt(Instant.now().minusSeconds(60)).expiresAt(Instant.now().plusSeconds(600));
		change.accept(claims);
		var header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").build();
		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
	}
}
