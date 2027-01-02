package com.digitalwallet.wallet.config;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.digitalwallet.wallet.dto.WalletTransactionHistoryResponse;
import com.digitalwallet.wallet.dto.WalletTransactionResponse;
import com.digitalwallet.wallet.entity.PaymentOperation;
import com.digitalwallet.wallet.entity.RefundOperation;
import com.digitalwallet.wallet.enums.PaymentFailure;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.WalletAlreadyExistsException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.exception.WalletNumberGenerationException;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.outbox.repository.OutboxEventRepository;
import com.digitalwallet.wallet.service.WalletPaymentService;
import com.digitalwallet.wallet.service.WalletRefundService;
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
	private static RSAKey paymentKey;
	private static HttpServer jwks;
	private MockMvc mvc;
	private static final String TRANSFERS = "/api/v1/wallets/me/transfers";
	private static final String HISTORY = "/api/v1/wallets/me/transactions";
	private static final String DEPOSITS = "/api/v1/wallets/me/deposits";
	private static final String WITHDRAWALS = "/api/v1/wallets/me/withdrawals";
	private static final String INTERNAL_PAYMENTS = "/internal/v1/payments";

	@MockitoBean
	private WalletService walletService;

	@MockitoBean
	private WalletPaymentService walletPaymentService;

	@MockitoBean
	private WalletRefundService walletRefundService;

	@MockitoBean
	private WalletTransactionService walletTransactionService;

	@MockitoBean
	private LedgerService ledgerService;

	@MockitoBean
	private OutboxEventRepository outboxEventRepository;

	@DynamicPropertySource
	static void configureKeys(DynamicPropertyRegistry registry) throws IOException, JOSEException {
		key = new RSAKeyGenerator(2048).keyID("wallet-test").generate();
		paymentKey = new RSAKeyGenerator(2048).keyID("payment-test").generate();
		String paymentPublicKey = Base64.getEncoder().encodeToString(paymentKey.toRSAPublicKey().getEncoded());
		registry.add("wallet.payment-service-public-key", () -> paymentPublicKey);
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

	@Test
	void onlyPaymentTokensWithValidClaimsCanReachInternalPayments() throws Exception {
		String path = INTERNAL_PAYMENTS + "/" + UUID.randomUUID();
		mvc.perform(get(path)).andExpect(status().isUnauthorized());
		for (String token : List.of(
				sign(key, c -> c.claim("scope", "payments.read")),
				serviceToken(key, c -> {}),
				serviceToken(paymentKey, c -> c.issuer("identity-service")),
				serviceToken(paymentKey, c -> c.subject("another-service")),
				serviceToken(paymentKey, c -> c.audience("digital-wallet-api")),
				serviceToken(paymentKey, c -> c.issueTime(null)),
				serviceToken(paymentKey, c -> c.expirationTime(null)),
				serviceToken(paymentKey, c -> c.expirationTime(Date.from(Instant.now().minusSeconds(1)))),
				serviceToken(paymentKey, c -> c.issueTime(Date.from(Instant.now().plusSeconds(5)))),
				serviceToken(paymentKey, c -> c.expirationTime(Date.from(Instant.now().plusSeconds(120)))))) {
			mvc.perform(get(path).header("Authorization", token)).andExpect(status().isUnauthorized());
		}
		mvc.perform(get("/api/v1/wallets/me").header("Authorization", serviceToken(paymentKey, c -> {})))
				.andExpect(status().isUnauthorized());
		verifyNoInteractions(walletPaymentService);
	}

	@Test
	void separatesPaymentReadAndWriteScopesAndValidatesPayload() throws Exception {
		String path = INTERNAL_PAYMENTS + "/" + UUID.randomUUID();
		String read = serviceToken(paymentKey, c -> c.claim("scope", "payments.read"));
		String write = serviceToken(paymentKey, c -> c.claim("scope", "payments.write"));
		mvc.perform(get(path).header("Authorization", write)).andExpect(status().isForbidden());
		mvc.perform(post(INTERNAL_PAYMENTS).header("Authorization", read)).andExpect(status().isForbidden());
		mvc.perform(get(path).header("Authorization", serviceToken(paymentKey, c -> c.claim("scope", null))))
				.andExpect(status().isForbidden());
		mvc.perform(post(INTERNAL_PAYMENTS).header("Authorization", write).contentType("application/json")
				.content("{}")).andExpect(status().isBadRequest());
		mvc.perform(get(INTERNAL_PAYMENTS + "/invalid").header("Authorization", read))
				.andExpect(status().isBadRequest());
		verifyNoInteractions(walletPaymentService);
	}

	@Test
	void exposesPaymentResultsAndDistinguishesMissingAndConflictingOperations() throws Exception {
		UUID id = UUID.randomUUID();
		UUID customer = UUID.randomUUID();
		UUID merchant = UUID.randomUUID();
		UUID transaction = UUID.randomUUID();
		String path = INTERNAL_PAYMENTS + "/" + id;
		String token = serviceToken(paymentKey, c -> {});
		String body = """
				{"paymentId":"%s","customerId":"%s","merchantUserId":"%s","amount":10,"currency":"TRY"}
				""".formatted(id, customer, merchant);
		var completed = new PaymentOperation(id, customer, merchant, BigDecimal.TEN, transaction, null);
		var failed = new PaymentOperation(id, customer, merchant, BigDecimal.TEN, null, PaymentFailure.INSUFFICIENT_FUNDS);
		when(walletPaymentService.process(id, customer, merchant, BigDecimal.TEN, "TRY"))
				.thenReturn(completed, failed).thenThrow(new IdempotencyConflictException());
		when(walletPaymentService.findResult(id)).thenReturn(Optional.empty(), Optional.of(failed));
		mvc.perform(get(path).header("Authorization", token)).andExpect(status().isNotFound());
		var post = post(INTERNAL_PAYMENTS).header("Authorization", token).contentType("application/json").content(body);
		mvc.perform(post).andExpect(status().isOk()).andExpect(jsonPath("$.paymentId").value(id.toString()))
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.transactionId").value(transaction.toString()))
				.andExpect(jsonPath("$.failureReason").doesNotExist());
		mvc.perform(post).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"))
				.andExpect(jsonPath("$.failureReason").value("INSUFFICIENT_FUNDS"))
				.andExpect(jsonPath("$.transactionId").doesNotExist());
		mvc.perform(get(path).header("Authorization", token)).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("FAILED"));
		mvc.perform(post).andExpect(status().isConflict());
	}

	private String serviceToken(RSAKey signingKey, Consumer<JWTClaimsSet.Builder> changes) throws JOSEException {
		Instant now = Instant.now();
		return sign(signingKey, claims -> {
			claims.issuer("payment-service").subject("payment-service").audience("wallet-service")
					.issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
					.claim("role", null).claim("scope", "payments.read payments.write");
			changes.accept(claims);
		});
	}

	@Test
	void refundLookupRequiresDedicatedReadScope() throws Exception {
		String path = "/internal/v1/refunds";
		UUID refundId = UUID.randomUUID();
		String lookup = path + "/" + refundId;
		String read = serviceToken(paymentKey, c -> c.claim("scope", "refunds.read"));
		mvc.perform(get(lookup)).andExpect(status().isUnauthorized());
		for (String scope : new String[] {"payments.read", "refunds.write"}) {
			mvc.perform(get(lookup).header("Authorization", serviceToken(paymentKey, c -> c.claim("scope", scope))))
					.andExpect(status().isForbidden());
		}
		mvc.perform(post(path).header("Authorization", read)).andExpect(status().isForbidden());
		verifyNoInteractions(walletRefundService);

		UUID transactionId = UUID.randomUUID();
		var completed = new RefundOperation(refundId, UUID.randomUUID(), transactionId, null);
		UUID failedId = UUID.randomUUID();
		var failed = new RefundOperation(failedId, UUID.randomUUID(), null, PaymentFailure.INSUFFICIENT_FUNDS);
		when(walletRefundService.findResult(refundId)).thenReturn(Optional.empty(), Optional.of(completed));
		when(walletRefundService.findResult(failedId)).thenReturn(Optional.of(failed));
		mvc.perform(get(lookup).header("Authorization", read)).andExpect(status().isNotFound());
		mvc.perform(get(lookup).header("Authorization", read)).andExpect(status().isOk())
				.andExpect(jsonPath("$.refundId").value(refundId.toString()))
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.transactionId").value(transactionId.toString()));
		mvc.perform(get(path + "/" + failedId).header("Authorization", read)).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("FAILED"))
				.andExpect(jsonPath("$.failureReason").value("INSUFFICIENT_FUNDS"));
	}

	@Test
	void internalRefundRequiresRefundScope() throws Exception {
		String path = "/internal/v1/refunds";
		UUID refundId = UUID.randomUUID();
		UUID paymentId = UUID.randomUUID();
		UUID transactionId = UUID.randomUUID();
		String body = """
				{"refundId":"%s","paymentId":"%s"}
				""".formatted(refundId, paymentId);
		mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
		mvc.perform(post(path).header("Authorization", serviceToken(paymentKey, c -> c.claim("scope", "payments.write")))
				.contentType("application/json").content(body)).andExpect(status().isForbidden());
		String refundToken = serviceToken(paymentKey, c -> c.claim("scope", "refunds.write"));
		mvc.perform(post(INTERNAL_PAYMENTS).header("Authorization", refundToken))
				.andExpect(status().isForbidden());
		mvc.perform(post(path).header("Authorization", refundToken).contentType("application/json")
				.content("{}")).andExpect(status().isBadRequest());
		verifyNoInteractions(walletRefundService);

		when(walletRefundService.process(refundId, paymentId))
				.thenReturn(new RefundOperation(refundId, paymentId, transactionId, null))
				.thenReturn(new RefundOperation(refundId, paymentId, null, PaymentFailure.INSUFFICIENT_FUNDS));
		var request = post(path).header("Authorization", refundToken).contentType("application/json").content(body);
		mvc.perform(request).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.transactionId").value(transactionId.toString()));
		mvc.perform(request).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("FAILED"))
				.andExpect(jsonPath("$.failureReason").value("INSUFFICIENT_FUNDS"));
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
		var receipt = new WalletTransactionResponse(UUID.randomUUID(), TransactionType.DEPOSIT, amount, amount, "TRY");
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
				.thenReturn(new WalletTransactionHistoryResponse(List.of(), 0, 20, false));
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
