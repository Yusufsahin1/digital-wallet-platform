package com.digitalwallet.wallet.config;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ImportAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
class WalletSecurityTests {

	private static RSAKey key;
	private static HttpServer jwks;
	private MockMvc mvc;

	@DynamicPropertySource
	static void configureKeys(DynamicPropertyRegistry registry) throws IOException, JOSEException {
		key = new RSAKeyGenerator(2048).keyID("wallet-test").generate();
		byte[] body = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
		jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		jwks.createContext("/keys", exchange -> {
			try (exchange) {
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
			}
		});
		jwks.start();
		registry.add("identity.jwt.jwk-set-uri", () -> "http://127.0.0.1:" + jwks.getAddress().getPort() + "/keys");
	}

	@AfterAll
	static void stopServer() {
		if (jwks != null) jwks.stop(0);
	}

	@BeforeEach
	void setUp(@Qualifier("springSecurityFilterChain") Filter security) {
		mvc = MockMvcBuilders.standaloneSetup(new TestEndpoints()).addFilters(security).build();
	}

	@ParameterizedTest
	@ValueSource(strings = {"CUSTOMER", "MERCHANT"})
	void allowsWalletOwners(String role) throws Exception {
		String bearer = sign(key, claims -> claims.claim("role", role));
		mvc.perform(post("/api/v1/wallets").header("Authorization", bearer)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/wallets").header("Authorization", bearer)).andExpect(status().isForbidden());
	}

	@Test
	void deniesAdminAndMissingRole() throws Exception {
		for (String role : new String[]{"ADMIN", null}) {
			String bearer = sign(key, claims -> claims.claim("role", role));
			mvc.perform(post("/api/v1/wallets").header("Authorization", bearer)).andExpect(status().isForbidden());
			mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer)).andExpect(status().isForbidden());
		}
	}

	@Test
	void rejectsMissingOrInvalidAccessTokens() throws Exception {
		mvc.perform(post("/api/v1/wallets")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/v1/wallets/me")).andExpect(status().isUnauthorized());
		var otherKey = new RSAKeyGenerator(2048).keyID(key.getKeyID()).generate();
		reject(sign(otherKey, claims -> claims.claim("role", "CUSTOMER")));
		reject(sign(key, claims -> claims.issuer("unexpected")));
		reject(sign(key, claims -> claims.audience("identity-refresh")));
		reject(sign(key, claims -> claims.claim("token_use", "refresh")));
		reject(sign(key, claims -> claims.subject("invalid")));
		reject(sign(key, claims -> claims.expirationTime(null)));
		reject(sign(key, claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(1)))));
	}

	private void reject(String bearer) throws Exception {
		mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer)).andExpect(status().isUnauthorized());
	}

	private String sign(RSAKey signingKey, Consumer<JWTClaimsSet.Builder> change) throws JOSEException {
		var claims = new JWTClaimsSet.Builder().issuer("identity-service").audience("digital-wallet-api")
				.subject(UUID.randomUUID().toString()).claim("role", "CUSTOMER")
				.expirationTime(Date.from(Instant.now().plusSeconds(600)));
		change.accept(claims);
		var header = new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build();
		var token = new SignedJWT(header, claims.build());
		token.sign(new RSASSASigner(signingKey));
		return "Bearer " + token.serialize();
	}

	@TestComponent
	@RestController
	private static class TestEndpoints {
		@PostMapping("/api/v1/wallets")
		void open() {
		}

		@GetMapping("/api/v1/wallets/me")
		void current() {
		}
	}
}
