package com.digitalwallet.payment.payment.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.digitalwallet.payment.payment.client.WalletPaymentClient;
import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.repository.PaymentRepository;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${PAYMENT_TEST_DB_URL}",
		"spring.datasource.password=${PAYMENT_TEST_DB_PASSWORD}",
		"payment.wallet.read-timeout=750ms"
})
class WalletPostingIT {

	private record Reply(int status, String body, boolean delay) {
	}

	private record Request(String path, String authorization, String body) {
	}

	private static final AtomicReference<Reply> REPLY = new AtomicReference<>();
	private static final AtomicReference<Request> REQUEST = new AtomicReference<>();
	private static final AtomicInteger CALLS = new AtomicInteger();
	private static RSAKey key;
	private static HttpServer walletServer;
	private static ExecutorService walletExecutor;

	@Autowired private WalletPostingService walletPostingService;
	@Autowired private WalletPaymentClient walletPaymentClient;
	@Autowired private PaymentRepository paymentRepository;
	@Autowired private TransactionTemplate transactionTemplate;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private ObjectMapper objectMapper;

	private final UUID customer = UUID.randomUUID();
	private final UUID merchant = UUID.randomUUID();
	private final UUID merchantUser = UUID.randomUUID();
	private final UUID application = UUID.randomUUID();
	private final UUID walletTransaction = UUID.randomUUID();
	private UUID paymentId;

	@DynamicPropertySource
	static void configureClient(DynamicPropertyRegistry properties) throws Exception {
		key = new RSAKeyGenerator(2048).generate();
		String privateKey = Base64.getEncoder().encodeToString(key.toRSAPrivateKey().getEncoded());
		walletServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		walletExecutor = Executors.newVirtualThreadPerTaskExecutor();
		walletServer.setExecutor(walletExecutor);
		walletServer.createContext("/internal/v1/payments", exchange -> {
			Reply reply = REPLY.get();
			try (exchange) {
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				REQUEST.set(new Request(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"), body));
				CALLS.incrementAndGet();
				if (reply.delay()) {
					try {
						Thread.sleep(1300);
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
						return;
					}
				}
				var json = reply.body().getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(reply.status(), json.length);
				exchange.getResponseBody().write(json);
			} catch (IOException exception) {
				if (!reply.delay()) throw exception;
			}
		});
		walletServer.start();
		properties.add("spring.cloud.discovery.client.simple.instances.wallet-service[0].uri",
				() -> "http://127.0.0.1:" + walletServer.getAddress().getPort());
		properties.add("payment.wallet.service-jwt-private-key", () -> privateKey);
	}

	@AfterAll
	static void stopWalletServer() {
		if (walletServer != null) walletServer.stop(0);
		if (walletExecutor != null) walletExecutor.close();
	}

	@BeforeEach
	void createPayment() {
		CALLS.set(0);
		REQUEST.set(null);
		jdbc.update("""
				insert into merchant_applications (id,user_id,business_name,business_description,status,reviewed_by,reviewed_at)
				values (?,?,'Cafe','Coffee','APPROVED',?,now())
				""", application, merchantUser, UUID.randomUUID());
		jdbc.update("""
				insert into merchants (id,user_id,application_id,merchant_code,business_name)
				values (?,?,?,'MRC-23456789','Cafe')
				""", merchant, merchantUser, application);
		paymentId = paymentRepository.saveAndFlush(Payment.create(customer, merchant, BigDecimal.TEN, UUID.randomUUID())).getId();
	}

	@AfterEach
	void cleanRecords() {
		jdbc.update("delete from payments where id=?", paymentId);
		jdbc.update("delete from merchants where id=?", merchant);
		jdbc.update("delete from merchant_applications where id=?", application);
	}

	private Payment current() {
		return paymentRepository.findById(paymentId).orElseThrow();
	}

	@Test
	void resolvesWalletThroughLoadBalancerAndSettlesOnce() throws Exception {
		REPLY.set(new Reply(200, completed(paymentId), false));
		assertThat(walletPostingService.post(paymentId)).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(current().getWalletTransactionId()).isEqualTo(walletTransaction);
		assertThat(walletPostingService.post(paymentId)).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(CALLS.get()).isOne();
		var body = objectMapper.readTree(REQUEST.get().body());
		assertThat(body.path("paymentId").asText()).isEqualTo(paymentId.toString());
		assertThat(body.path("customerId").asText()).isEqualTo(customer.toString());
		assertThat(body.path("merchantUserId").asText()).isEqualTo(merchantUser.toString());
		assertThat(body.path("amount").decimalValue()).isEqualByComparingTo("10.00");
		assertThat(body.path("currency").asText()).isEqualTo("TRY");
		assertToken("payments.write");

		assertThat(walletPaymentClient.findPayment(paymentId).transactionId()).isEqualTo(walletTransaction);
		assertThat(REQUEST.get().path()).isEqualTo("/internal/v1/payments/" + paymentId);
		assertToken("payments.read");
	}

	@Test
	void persistsDefinitiveBusinessFailure() {
		REPLY.set(new Reply(200, """
				{"paymentId":"%s","status":"FAILED","failureReason":"INSUFFICIENT_FUNDS"}
				""".formatted(paymentId), false));
		assertThat(walletPostingService.post(paymentId)).isEqualTo(PaymentStatus.FAILED);
		assertThat(current().getFailureReason()).isEqualTo("INSUFFICIENT_FUNDS");
	}

	@Test
	void timeoutLeavesPaymentPendingWithoutRetry() {
		REPLY.set(new Reply(200, completed(paymentId), true));
		assertThat(walletPostingService.post(paymentId)).isEqualTo(PaymentStatus.PENDING);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(CALLS.get()).isOne();
	}

	@Test
	void technicalErrorLeavesPaymentPendingAndBadRepliesCannotSettleIt() {
		REPLY.set(new Reply(503, "{}", false));
		assertThat(walletPostingService.post(paymentId)).isEqualTo(PaymentStatus.PENDING);
		REPLY.set(new Reply(200, completed(UUID.randomUUID()), false));
		assertThatThrownBy(() -> walletPostingService.post(paymentId)).isInstanceOf(IllegalStateException.class);
		REPLY.set(new Reply(409, "{}", false));
		assertThatThrownBy(() -> walletPostingService.post(paymentId)).isInstanceOf(HttpClientErrorException.Conflict.class);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.PENDING);
	}

	@Test
	void rejectsPostingInsideAnOpenTransaction() {
		assertThatThrownBy(() -> transactionTemplate.execute(status -> walletPostingService.post(paymentId)))
				.isInstanceOf(IllegalTransactionStateException.class);
		assertThat(CALLS.get()).isZero();
	}

	private String completed(UUID id) {
		return """
				{"paymentId":"%s","status":"COMPLETED","transactionId":"%s"}
				""".formatted(id, walletTransaction);
	}

	private void assertToken(String scope) throws Exception {
		var token = SignedJWT.parse(REQUEST.get().authorization().substring("Bearer ".length()));
		assertThat(token.verify(new RSASSAVerifier(key.toRSAPublicKey()))).isTrue();
		var claims = token.getJWTClaimsSet();
		assertThat(claims.getIssuer()).isEqualTo("payment-service");
		assertThat(claims.getSubject()).isEqualTo("payment-service");
		assertThat(claims.getAudience()).containsExactly("wallet-service");
		assertThat(claims.getStringClaim("scope")).isEqualTo(scope);
		assertThat(Duration.between(claims.getIssueTime().toInstant(), claims.getExpirationTime().toInstant()))
				.isEqualTo(Duration.ofSeconds(60));
	}
}
