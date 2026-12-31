package com.digitalwallet.wallet.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import com.digitalwallet.wallet.dto.WalletTransactionHistory;
import com.digitalwallet.wallet.dto.WalletTransactionResult;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.WalletAlreadyExistsException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.exception.WalletNumberGenerationException;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.service.WalletPaymentService;
import com.digitalwallet.wallet.service.WalletService;
import com.digitalwallet.wallet.service.WalletTransactionService;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ImportAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
class WalletSecurityTests {

	private static RSAKey key;
	private static HttpServer jwks;
	private MockMvc mvc;
	private static final String TRANSFERS = "/api/v1/wallets/me/transfers";
	private static final String HISTORY = "/api/v1/wallets/me/transactions";
	private static final String DEPOSITS = "/api/v1/wallets/me/deposits";
	private static final String WITHDRAWALS = "/api/v1/wallets/me/withdrawals";

	@MockitoBean
	private WalletService walletService;

	@MockitoBean
	private WalletPaymentService walletPaymentService;

	@MockitoBean
	private WalletTransactionService walletTransactionService;

	@MockitoBean
	private LedgerService ledgerService;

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
	void setUp(WebApplicationContext context, @Qualifier("springSecurityFilterChain") Filter security) {
		mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
	}

	@ParameterizedTest
	@ValueSource(strings = {"CUSTOMER", "MERCHANT"})
	void allowsWalletOwners(String role) throws Exception {
		UUID owner = UUID.randomUUID();
		String bearer = sign(key, claims -> claims.subject(owner.toString()).claim("role", role));
		mvc.perform(post("/api/v1/wallets").header("Authorization", bearer))
				.andExpect(status().isCreated()).andExpect(header().string("Location", "/api/v1/wallets/me"));
		mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer)).andExpect(status().isOk());
		mvc.perform(get("/api/v1/wallets").header("Authorization", bearer)).andExpect(status().isForbidden());
		verify(walletService).openWallet(owner, WalletType.valueOf(role));
		verify(walletService).current(owner);
	}

	@Test
	void deniesAdminAndMissingRole() throws Exception {
		for (String role : new String[]{"ADMIN", "ADMIN CUSTOMER", null}) {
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

	@ParameterizedTest
	@ValueSource(strings = {"CUSTOMER", "MERCHANT"})
	void postsTransactionsForAuthenticatedOwner(String role) throws Exception {
		UUID owner = UUID.randomUUID();
		String bearer = sign(key, claims -> claims.subject(owner.toString()).claim("role", role));
		UUID depositKey = UUID.randomUUID();
		UUID withdrawalKey = UUID.randomUUID();
		BigDecimal amount = new BigDecimal("100.5");
		var receipt = new WalletTransactionResult(UUID.randomUUID(), TransactionType.DEPOSIT, amount, amount, "TRY");
		when(walletTransactionService.deposit(owner, depositKey, amount)).thenReturn(receipt);
		mvc.perform(post(DEPOSITS).header("Authorization", bearer).header("Idempotency-Key", depositKey.toString())
						.contentType("application/json").content("{\"amount\":100.500}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.transactionId").value(receipt.transactionId().toString()))
				.andExpect(jsonPath("$.balanceAfter").value(100.5));
		mvc.perform(post(WITHDRAWALS).header("Authorization", bearer).header("Idempotency-Key", withdrawalKey.toString())
						.contentType("application/json").content("{\"amount\":1.00}"))
				.andExpect(status().isOk());
		verify(walletTransactionService).withdraw(owner, withdrawalKey, BigDecimal.ONE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"amount\":null}", "{\"amount\":0.99}", "{\"amount\":50000.01}",
			"{\"amount\":100.555}", "{\"amount\":\"10\"}", "{\"amount\":1,\"userId\":5}",
			"{\"amount\":1,\"amount\":2}", "{\"amount\":1} {}"})
	void rejectsInvalidTransactionBody(String body) throws Exception {
		mvc.perform(post(DEPOSITS).header("Authorization", sign(key, c -> {}))
						.header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json").content(body))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
		verifyNoInteractions(walletTransactionService);
	}

	@Test
	void requiresOneFullUuid() throws Exception {
		String bearer = sign(key, c -> {});
		String id = UUID.randomUUID().toString();
		for (String[] keys : new String[][]{{}, {"1-2-3-4-5"}, {id, id}}) {
			var request = post(DEPOSITS).header("Authorization", bearer);
			for (String value : keys) request.header("Idempotency-Key", value);
			mvc.perform(request.contentType("application/json").content("{\"amount\":50000}"))
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail")
							.value("Provide one UUID in the Idempotency-Key header."));
		}
		verifyNoInteractions(walletTransactionService);
	}

	@ParameterizedTest
	@ValueSource(strings = {DEPOSITS, WITHDRAWALS})
	void rejectsAnonymousAndAdminTransactions(String path) throws Exception {
		mvc.perform(post(path)).andExpect(status().isUnauthorized());
		mvc.perform(post(path).header("Authorization", sign(key, c -> c.claim("role", "ADMIN"))))
				.andExpect(status().isForbidden());
		verifyNoInteractions(walletTransactionService);
	}

	@Test
	void returnsConflictForInsufficientBalanceAndKeyReuse() throws Exception {
		UUID owner = UUID.randomUUID();
		UUID id = UUID.randomUUID();
		String bearer = sign(key, c -> c.subject(owner.toString()));
		when(walletTransactionService.withdraw(owner, id, BigDecimal.ONE))
				.thenThrow(new InsufficientBalanceException()).thenThrow(new IdempotencyConflictException());
		for (int i = 0; i < 2; i++) {
			mvc.perform(post(WITHDRAWALS).header("Authorization", bearer).header("Idempotency-Key", id.toString())
							.contentType("application/json").content("{\"amount\":1}"))
					.andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"CUSTOMER", "MERCHANT"})
	void readsOwnerHistoryWithDefaultPage(String role) throws Exception {
		UUID owner = UUID.randomUUID();
		String bearer = sign(key, c -> c.subject(owner.toString()).claim("role", role));
		when(walletTransactionService.history(owner, 0, 20))
				.thenReturn(new WalletTransactionHistory(List.of(), 0, 20, false));
		mvc.perform(get(HISTORY).header("Authorization", bearer))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
				.andExpect(jsonPath("$.page").value(0)).andExpect(jsonPath("$.size").value(20))
				.andExpect(jsonPath("$.hasNext").value(false));
	}

	@ParameterizedTest
	@ValueSource(strings = {"page=-1", "page=1000001", "size=0", "size=101", "size=invalid"})
	void rejectsInvalidHistoryPage(String query) throws Exception {
		mvc.perform(get(HISTORY + "?" + query).header("Authorization", sign(key, c -> {})))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
		verifyNoInteractions(walletTransactionService);
	}

	@Test
	void restrictsHistoryToWalletOwners() throws Exception {
		mvc.perform(get(HISTORY)).andExpect(status().isUnauthorized());
		mvc.perform(get(HISTORY).header("Authorization", sign(key, c -> c.claim("role", "ADMIN"))))
				.andExpect(status().isForbidden());
		verifyNoInteractions(walletTransactionService);
	}

	@Test
	void transfersFromAuthenticatedCustomerWithLeadingZerosInRecipientNumber() throws Exception {
		UUID owner = UUID.randomUUID();
		UUID id = UUID.randomUUID();
		mvc.perform(post(TRANSFERS).header("Authorization", sign(key, c -> c.subject(owner.toString())))
						.header("Idempotency-Key", id.toString()).contentType("application/json")
						.content("{\"recipientWalletNumber\":\"000123456789\",\"amount\":0.010}"))
				.andExpect(status().isOk());
		verify(walletTransactionService).transfer(owner, id, "000123456789", new BigDecimal("0.01"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"amount\":1}", "{\"recipientWalletNumber\":\"123\",\"amount\":1}",
			"{\"recipientWalletNumber\":\"123456789012\",\"amount\":25000.01}",
			"{\"recipientWalletNumber\":\"123456789012\",\"amount\":0.011}",
			"{\"recipientWalletNumber\":\"123456789012\",\"amount\":1,\"sender\":\"another\"}"})
	void rejectsInvalidTransfers(String body) throws Exception {
		mvc.perform(post(TRANSFERS).header("Authorization", sign(key, c -> {}))
						.header("Idempotency-Key", UUID.randomUUID().toString()).contentType("application/json").content(body))
				.andExpect(status().isBadRequest());
		verifyNoInteractions(walletTransactionService);
	}

	@Test
	void onlyCustomersCanSendTransfers() throws Exception {
		mvc.perform(post(TRANSFERS)).andExpect(status().isUnauthorized());
		for (String role : List.of("ADMIN", "MERCHANT")) {
			mvc.perform(post(TRANSFERS).header("Authorization", sign(key, c -> c.claim("role", role))))
					.andExpect(status().isForbidden());
		}
		verifyNoInteractions(walletTransactionService);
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

	@Test
	void probeDoesNotCreateAWallet() throws Exception {
		mvc.perform(options("/api/v1/wallets")).andExpect(status().isOk());
		verifyNoInteractions(walletService);
	}

	@Test
	void rejectsClientSuppliedWalletData() throws Exception {
		String bearer = sign(key, claims -> claims.claim("role", "CUSTOMER"));
		mvc.perform(post("/api/v1/wallets").header("Authorization", bearer)
						.contentType("application/json").content("{\"walletType\":\"MERCHANT\",\"balance\":100}"))
				.andExpect(status().isBadRequest());
		verifyNoInteractions(walletService);
	}

	@Test
	void returnsProblemDetailsForWalletErrors() throws Exception {
		UUID owner = UUID.randomUUID();
		String bearer = sign(key, claims -> claims.subject(owner.toString()));
		when(walletService.current(owner)).thenThrow(new WalletNotFoundException());
		when(walletService.openWallet(owner, WalletType.CUSTOMER))
				.thenThrow(new WalletAlreadyExistsException()).thenThrow(new WalletNumberGenerationException());
		mvc.perform(get("/api/v1/wallets/me").header("Authorization", bearer))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
		mvc.perform(post("/api/v1/wallets").header("Authorization", bearer))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.status").value(409));
		mvc.perform(post("/api/v1/wallets").header("Authorization", bearer))
				.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.status").value(503));
	}
}
