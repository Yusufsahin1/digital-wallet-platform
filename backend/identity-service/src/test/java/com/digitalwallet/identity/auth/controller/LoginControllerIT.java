package com.digitalwallet.identity.auth.controller;

import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.UUID;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import com.digitalwallet.identity.auth.dto.LoginResponse;
import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.service.RefreshTokenService;
import com.digitalwallet.identity.auth.service.RegistrationService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=${IDENTITY_TEST_DB_URL}",
		"spring.datasource.password=${IDENTITY_TEST_DB_PASSWORD}"
})
@AutoConfigureMockMvc
@Transactional
class LoginControllerIT {

	@Autowired
	private RegistrationService registrationService;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private MockMvc mockMvc;
	private final String email = UUID.randomUUID() + "@example.test";
	private final String password = "login integration passphrase";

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

		var jwks = mockMvc.perform(get("/.well-known/jwks.json")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		var keys = JWKSet.parse(jwks).getKeys();
		assertThat(keys).hasSize(1);
		var key = keys.getFirst();
		assertThat(key.toJSONObject()).containsOnlyKeys("kty", "use", "alg", "kid", "n", "e");
		assertThat(key.toRSAKey().toRSAPublicKey()).isEqualTo(signingKeys.getPublic());
		assertThat(key.getKeyID()).isNotBlank().isEqualTo(SignedJWT.parse(body.accessToken()).getHeader().getKeyID());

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
	void rotatesRefreshCookieAndRevokesOnlyTheReplayedSession(@Autowired KeyPair signingKeys) throws Exception {
		registrationService.register(new RegistrationRequest(email, password));
		Cookie original = openSession();
		Cookie independent = openSession();
		var refreshed = sessionRequest("refresh", original).andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.accessToken").isString())
				.andExpect(jsonPath("$.refreshToken").doesNotExist()).andReturn().getResponse();
		Cookie rotated = refreshed.getCookie("refresh_token");
		var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) signingKeys.getPublic()).build();
		var before = decoder.decode(original.getValue());
		var after = decoder.decode(rotated.getValue());
		assertThat(after.getId()).isNotEqualTo(before.getId());
		assertThat(after.getExpiresAt()).isEqualTo(before.getExpiresAt());
		assertThat(after.getAudience()).containsExactly("identity-refresh");
		assertThat(after.getClaims()).doesNotContainKeys("role", "password", "email");

		sessionRequest("refresh", original).andExpect(status().isUnauthorized())
				.andExpect(cookie().maxAge("refresh_token", 0));
		sessionRequest("refresh", rotated).andExpect(status().isUnauthorized());
		sessionRequest("refresh", independent).andExpect(status().isOk());
	}

	@Test
	void requiresCustomHeaderAndRevokesOnLogout() throws Exception {
		registrationService.register(new RegistrationRequest(email, password));
		Cookie cookie = openSession();
		for (String path : new String[]{"refresh", "logout"}) {
			mockMvc.perform(post("/api/v1/auth/" + path).cookie(cookie)).andExpect(status().isForbidden());
		}
		sessionRequest("logout", cookie).andExpect(status().isNoContent())
				.andExpect(cookie().maxAge("refresh_token", 0));
		sessionRequest("logout", cookie).andExpect(status().isNoContent());
		sessionRequest("refresh", cookie).andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsMissingMalformedAndAccessTokens() throws Exception {
		mockMvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest"))
				.andExpect(status().isUnauthorized());
		sessionRequest("refresh", new Cookie("refresh_token", "invalid")).andExpect(status().isUnauthorized());
		registrationService.register(new RegistrationRequest(email, password));
		var response = login(credentials(password)).andReturn().getResponse();
		var body = objectMapper.readValue(response.getContentAsByteArray(), LoginResponse.class);
		sessionRequest("refresh", new Cookie("refresh_token", body.accessToken())).andExpect(status().isUnauthorized());
		sessionRequest("refresh", response.getCookie("refresh_token")).andExpect(status().isOk());
	}

	@Test
	void cleanupOnlyRemovesExpiredSessions(@Autowired JdbcTemplate jdbc,
			@Autowired RefreshTokenService refreshTokenService) throws Exception {
		var user = registrationService.register(new RegistrationRequest(email, password));
		openSession();
		jdbc.update("UPDATE refresh_sessions SET expires_at = now() WHERE user_id = ?", user.id());
		Cookie active = openSession();
		refreshTokenService.removeExpiredSessions();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_sessions WHERE user_id = ?",
				Integer.class, user.id())).isEqualTo(1);
		sessionRequest("refresh", active).andExpect(status().isOk());
	}

	@Test
	void rejectsExpiredSession(@Autowired JdbcTemplate jdbc) throws Exception {
		var user = registrationService.register(new RegistrationRequest(email, password));
		Cookie cookie = openSession();
		jdbc.update("UPDATE refresh_sessions SET expires_at = now() WHERE user_id = ?", user.id());
		sessionRequest("refresh", cookie).andExpect(status().isUnauthorized());
	}

	@Test
	void suspendedAccountLosesItsSession(@Autowired JdbcTemplate jdbc) throws Exception {
		var user = registrationService.register(new RegistrationRequest(email, password));
		Cookie cookie = openSession();
		jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE id = ?", user.id());
		sessionRequest("refresh", cookie).andExpect(status().isUnauthorized());
		entityManager.flush();
		entityManager.clear();
		jdbc.update("UPDATE users SET status = 'ACTIVE' WHERE id = ?", user.id());
		sessionRequest("refresh", cookie).andExpect(status().isUnauthorized());
	}

	private Cookie openSession() throws Exception {
		Cookie cookie = login(credentials(password)).andExpect(status().isOk())
				.andExpect(cookie().httpOnly("refresh_token", true))
				.andExpect(cookie().secure("refresh_token", true))
				.andExpect(cookie().path("refresh_token", "/api/v1/auth"))
				.andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("SameSite=Strict")))
				.andExpect(jsonPath("$.refreshToken").doesNotExist())
				.andReturn().getResponse().getCookie("refresh_token");
		entityManager.flush();
		entityManager.clear();
		return cookie;
	}

	private ResultActions sessionRequest(String operation, Cookie cookie) throws Exception {
		return mockMvc.perform(post("/api/v1/auth/" + operation).cookie(cookie)
				.header("X-Requested-With", "XMLHttpRequest"));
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
