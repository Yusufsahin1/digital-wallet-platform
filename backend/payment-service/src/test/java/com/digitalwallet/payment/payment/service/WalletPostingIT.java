package com.digitalwallet.payment.payment.service;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.digitalwallet.payment.payment.client.WalletPaymentClient;
import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.repository.PaymentRepository;
import com.digitalwallet.payment.refund.client.WalletRefundClient;
import com.digitalwallet.payment.refund.dto.RefundSubmission;
import com.digitalwallet.payment.refund.enums.RefundStatus;
import com.digitalwallet.payment.refund.repository.RefundRepository;
import com.digitalwallet.payment.refund.service.RefundService;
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
import org.springframework.cloud.client.discovery.simple.SimpleDiscoveryProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
		"spring.datasource.url=${PAYMENT_TEST_DB_URL}",
		"spring.datasource.password=${PAYMENT_TEST_DB_PASSWORD}",
		"spring.cloud.loadbalancer.cache.enabled=false",
		"payment.wallet.read-timeout=750ms"
})
class WalletPostingIT {

	private record Reply(int status, String body, boolean delay) {
	}

	private record Request(String path, String authorization, String body) {
	}

	private static final AtomicReference<Reply> REPLY = new AtomicReference<>();
	private static final AtomicReference<Reply> LOOKUP_REPLY = new AtomicReference<>();
	private static final AtomicReference<Request> REQUEST = new AtomicReference<>();
	private static final AtomicInteger CALLS = new AtomicInteger();
	private static volatile CyclicBarrier responseBarrier;
	private static RSAKey key;
	private static HttpServer walletServer;
	private static ExecutorService walletExecutor;

	@Autowired private WalletPostingService walletPostingService;
	@Autowired private SimpleDiscoveryProperties simpleDiscoveryProperties;
	@Autowired private RefundService refundService;
	@Autowired private RefundRepository refundRepository;
	@Autowired private WalletPaymentClient walletPaymentClient;
	@Autowired private WalletRefundClient walletRefundClient;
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
		walletServer.createContext("/internal/v1/", exchange -> {
			Reply lookup = LOOKUP_REPLY.get();
			Reply reply = lookup != null && "GET".equals(exchange.getRequestMethod()) ? lookup : REPLY.get();
			try (exchange) {
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				REQUEST.set(new Request(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("Authorization"), body));
				CALLS.incrementAndGet();
				// Hold both responses until the initial POST and the reconciliation GET are in flight.
				CyclicBarrier barrier = responseBarrier;
				if (barrier != null) {
					try {
						barrier.await(5, TimeUnit.SECONDS);
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
						return;
					} catch (BrokenBarrierException | TimeoutException exception) {
						exchange.sendResponseHeaders(503, -1);
						return;
					}
				}
				if (reply.delay()) {
					try {
						Thread.sleep(1300);
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
						return;
					}
				}
				String response = reply.body();
				if (response.contains("__REFUND_ID__")) {
					String refundId = new ObjectMapper().readTree(body).path("refundId").asText();
					response = response.replace("__REFUND_ID__", refundId);
				}
				var json = response.getBytes(StandardCharsets.UTF_8);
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
		LOOKUP_REPLY.set(null);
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
		responseBarrier = null;
		jdbc.update("delete from refunds where payment_id=?", paymentId);
		jdbc.update("delete from payments where id=?", paymentId);
		jdbc.update("delete from merchants where id=?", merchant);
		jdbc.update("delete from merchant_applications where id=?", application);
	}

	private Payment current() {
		return paymentRepository.findById(paymentId).orElseThrow();
	}

	@Test
	void missingWalletInstanceLeavesPaymentAndRefundPending() {
		var instances = simpleDiscoveryProperties.getInstances();
		var wallet = instances.remove("wallet-service");
		try {
			assertThat(walletPostingService.post(paymentId)).isEqualTo(PaymentStatus.PENDING);
			assertThat(current().getStatus()).isEqualTo(PaymentStatus.PENDING);
			completeOriginalPayment();
			var refund = refundService.submit(paymentId, merchantUser, UUID.randomUUID());
			assertThat(refund.status()).isEqualTo(RefundStatus.PENDING);
			assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
			assertThat(CALLS.get()).isZero();
		} finally {
			instances.put("wallet-service", wallet);
		}
	}

	@Test
	void postingAndLookupApplyTheSameWalletResultOnlyOnce() throws Exception {
		REPLY.set(new Reply(200, completed(paymentId), false));
		LOOKUP_REPLY.set(REPLY.get());
		responseBarrier = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var post = executor.submit(() -> walletPostingService.post(paymentId));
			var lookup = executor.submit(() -> walletPostingService.reconcile(paymentId));
			assertThat(post.get(10, TimeUnit.SECONDS)).isEqualTo(PaymentStatus.COMPLETED);
			assertThat(lookup.get(10, TimeUnit.SECONDS)).isEqualTo(PaymentStatus.COMPLETED);
		}
		assertThat(CALLS.get()).isEqualTo(2);
		assertThat(current().getWalletTransactionId()).isEqualTo(walletTransaction);
		assertThat(jdbc.queryForObject("select version from payments where id=?", Long.class, paymentId)).isEqualTo(1L);
	}

	@Test
	void reconcilesStoredPaymentWithoutRepostingOrRecheckingFinalState() throws Exception {
		LOOKUP_REPLY.set(new Reply(200, completed(paymentId), false));
		assertThat(walletPostingService.reconcile(paymentId)).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(current().getWalletTransactionId()).isEqualTo(walletTransaction);
		assertToken("payments.read");
		assertThat(walletPostingService.reconcile(paymentId)).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(CALLS.get()).isOne();
	}

	@Test
	void missingPaymentIsPostedOnceWithOriginalDetails() throws Exception {
		LOOKUP_REPLY.set(new Reply(404, "", false));
		REPLY.set(new Reply(200, completed(paymentId), false));
		assertThat(walletPostingService.reconcile(paymentId)).isEqualTo(PaymentStatus.COMPLETED);
		assertThat(CALLS.get()).isEqualTo(2);
		assertToken("payments.write");
		var body = objectMapper.readTree(REQUEST.get().body());
		assertThat(body.path("paymentId").asText()).isEqualTo(paymentId.toString());
		assertThat(body.path("customerId").asText()).isEqualTo(customer.toString());
		assertThat(body.path("merchantUserId").asText()).isEqualTo(merchantUser.toString());
		assertThat(body.path("amount").decimalValue()).isEqualByComparingTo("10.00");
	}

	@Test
	void uncertainOrInvalidLookupCannotTriggerPostingOrSettlePayment() {
		LOOKUP_REPLY.set(new Reply(200, completed(paymentId), true));
		assertThat(walletPostingService.reconcile(paymentId)).isEqualTo(PaymentStatus.PENDING);
		LOOKUP_REPLY.set(new Reply(503, "{}", false));
		assertThat(walletPostingService.reconcile(paymentId)).isEqualTo(PaymentStatus.PENDING);
		LOOKUP_REPLY.set(new Reply(403, "{}", false));
		assertThatThrownBy(() -> walletPostingService.reconcile(paymentId))
				.isInstanceOf(HttpClientErrorException.Forbidden.class);
		LOOKUP_REPLY.set(new Reply(200, completed(UUID.randomUUID()), false));
		assertThatThrownBy(() -> walletPostingService.reconcile(paymentId)).isInstanceOf(IllegalStateException.class);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(CALLS.get()).isEqualTo(4);
	}

	private UUID pendingRefund() {
		completeOriginalPayment();
		REPLY.set(new Reply(503, "{}", false));
		return refundService.submit(paymentId, merchantUser, UUID.randomUUID()).id();
	}

	@Test
	void missingRefundReusesBothIdsAndLeavesUncertainRetryPending() throws Exception {
		UUID refundId = pendingRefund();
		LOOKUP_REPLY.set(new Reply(404, "", false));
		assertThat(refundService.reconcile(refundId)).isEqualTo(RefundStatus.PENDING);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
		assertThat(CALLS.get()).isEqualTo(3);
		assertToken("refunds.write");
		var body = objectMapper.readTree(REQUEST.get().body());
		assertThat(body.path("refundId").asText()).isEqualTo(refundId.toString());
		assertThat(body.path("paymentId").asText()).isEqualTo(paymentId.toString());
	}

	@Test
	void storedRejectionRestoresPaymentAndOldLookupCannotAffectNewAttempt() {
		UUID refundId = pendingRefund();
		LOOKUP_REPLY.set(new Reply(200, """
				{"refundId":"%s","status":"FAILED","failureReason":"INSUFFICIENT_FUNDS"}
				""".formatted(refundId), false));
		assertThat(refundService.reconcile(refundId)).isEqualTo(RefundStatus.FAILED);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
		var next = refundService.submit(paymentId, merchantUser, UUID.randomUUID());
		assertThat(next.id()).isNotEqualTo(refundId);
		assertThat(refundService.reconcile(refundId)).isEqualTo(RefundStatus.FAILED);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
		assertThat(CALLS.get()).isEqualTo(3);
	}

	@Test
	void competingRefundLookupsSettleBothRecordsOnce() throws Exception {
		UUID refundId = pendingRefund();
		UUID transactionId = UUID.randomUUID();
		LOOKUP_REPLY.set(new Reply(200, """
				{"refundId":"%s","status":"COMPLETED","transactionId":"%s"}
				""".formatted(refundId, transactionId), false));
		var start = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<RefundStatus> reconcile = () -> {
				start.await(10, TimeUnit.SECONDS);
				return refundService.reconcile(refundId);
			};
			var first = executor.submit(reconcile);
			var second = executor.submit(reconcile);
			assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(RefundStatus.COMPLETED);
			assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo(RefundStatus.COMPLETED);
		}
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(refundRepository.findById(refundId).orElseThrow().getWalletTransactionId()).isEqualTo(transactionId);
		assertToken("refunds.read");
	}

	@Test
	void refundUsesRefundScopeAndSettlesBothRecords() throws Exception {
		completeOriginalPayment();
		UUID refundTransactionId = UUID.randomUUID();
		REPLY.set(refundReply(refundTransactionId, false));
		UUID requestKey = UUID.randomUUID();
		var refund = refundService.submit(paymentId, merchantUser, requestKey);
		assertThat(refund.created()).isTrue();
		assertThat(refund.status()).isEqualTo(RefundStatus.COMPLETED);
		assertThat(refund.amount()).isEqualByComparingTo("10.00");
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(current().getWalletTransactionId()).isEqualTo(walletTransaction);
		assertThat(refundRepository.findById(refund.id()).orElseThrow().getWalletTransactionId())
				.isEqualTo(refundTransactionId);
		assertThat(REQUEST.get().path()).isEqualTo("/internal/v1/refunds");
		var body = objectMapper.readTree(REQUEST.get().body());
		assertThat(body.path("paymentId").asText()).isEqualTo(paymentId.toString());
		assertThat(body.path("refundId").asText()).isEqualTo(refund.id().toString());
		assertThat(body.has("amount")).isFalse();
		assertToken("refunds.write");
		var replay = refundService.submit(paymentId, merchantUser, requestKey);
		assertThat(replay.id()).isEqualTo(refund.id());
		assertThat(replay.created()).isFalse();
		assertThat(CALLS.get()).isOne();
	}

	@Test
	void refundRequiresOwnerAndDefinitiveRejectionAllowsNewAttempt() {
		completeOriginalPayment();
		assertThatThrownBy(() -> refundService.submit(paymentId, UUID.randomUUID(), UUID.randomUUID()))
				.isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
		assertThat(CALLS.get()).isZero();
		REPLY.set(new Reply(200, """
				{"refundId":"__REFUND_ID__","status":"FAILED","failureReason":"BALANCE_LIMIT_EXCEEDED"}
				""", false));
		UUID requestKey = UUID.randomUUID();
		var failed = refundService.submit(paymentId, merchantUser, requestKey);
		assertThat(failed.status()).isEqualTo(RefundStatus.FAILED);
		assertThat(failed.failureReason()).isEqualTo("BALANCE_LIMIT_EXCEEDED");
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.COMPLETED);

		REPLY.set(refundReply(UUID.randomUUID(), false));
		assertThat(refundService.submit(paymentId, merchantUser, requestKey).status()).isEqualTo(RefundStatus.FAILED);
		assertThat(refundService.submit(paymentId, merchantUser, UUID.randomUUID()).status())
				.isEqualTo(RefundStatus.COMPLETED);
		assertThat(CALLS.get()).isEqualTo(2);
	}

	@Test
	void refundTimeoutLeavesBothRecordsPendingWithoutSendingAnotherRequest() {
		completeOriginalPayment();
		REPLY.set(refundReply(UUID.randomUUID(), true));
		UUID requestKey = UUID.randomUUID();
		var pending = refundService.submit(paymentId, merchantUser, requestKey);
		assertThat(pending.status()).isEqualTo(RefundStatus.PENDING);
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);
		assertThat(refundRepository.findById(pending.id()).orElseThrow().getStatus()).isEqualTo(RefundStatus.PENDING);
		assertThat(refundService.submit(paymentId, merchantUser, requestKey).id()).isEqualTo(pending.id());
		assertThatThrownBy(() -> refundService.submit(paymentId, merchantUser, UUID.randomUUID()))
				.isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(409));
		assertThat(CALLS.get()).isOne();
	}

	@Test
	void concurrentRefundsWithSameKeyShareOneAttemptAndOneWalletCall() throws Exception {
		completeOriginalPayment();
		UUID key = UUID.randomUUID();
		UUID transactionId = UUID.randomUUID();
		REPLY.set(refundReply(transactionId, false));
		var start = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<RefundSubmission> submit = () -> {
				start.await(10, TimeUnit.SECONDS);
				return refundService.submit(paymentId, merchantUser, key);
			};
			var first = executor.submit(submit);
			var second = executor.submit(submit);
			var a = first.get(15, TimeUnit.SECONDS);
			var b = second.get(15, TimeUnit.SECONDS);
			assertThat(a.id()).isEqualTo(b.id());
			assertThat(List.of(a.created(), b.created())).containsExactlyInAnyOrder(true, false);
			assertThat(refundRepository.findById(a.id()).orElseThrow().getWalletTransactionId()).isEqualTo(transactionId);
		}
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(CALLS.get()).isOne();
	}

	@Test
	void competingRefundAttemptsSendOnlyOneWalletRequest() throws Exception {
		completeOriginalPayment();
		REPLY.set(refundReply(UUID.randomUUID(), false));
		var start = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Boolean> submit = () -> {
				start.await(10, TimeUnit.SECONDS);
				try {
					return refundService.submit(paymentId, merchantUser, UUID.randomUUID()).created();
				} catch (ResponseStatusException exception) {
					assertThat(exception.getStatusCode().value()).isEqualTo(409);
					return false;
				}
			};
			var first = executor.submit(submit);
			var second = executor.submit(submit);
			assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(true, false);
		}
		assertThat(current().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(CALLS.get()).isOne();
	}

	private void completeOriginalPayment() {
		transactionTemplate.executeWithoutResult(transaction -> paymentRepository.findForSettlementById(paymentId)
				.orElseThrow().complete(walletTransaction));
	}

	private static Reply refundReply(UUID transactionId, boolean delay) {
		return new Reply(200, """
				{"refundId":"__REFUND_ID__","status":"COMPLETED","transactionId":"%s"}
				""".formatted(transactionId), delay);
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
	void looksUpRefundWithReadScopeAndPreservesNotFound() throws Exception {
		UUID refundId = UUID.randomUUID();
		REPLY.set(new Reply(200, """
				{"refundId":"%s","status":"COMPLETED","transactionId":"%s"}
				""".formatted(refundId, walletTransaction), false));
		var result = walletRefundClient.findRefund(refundId);
		assertThat(result.refundId()).isEqualTo(refundId);
		assertThat(result.transactionId()).isEqualTo(walletTransaction);
		assertThat(REQUEST.get().path()).isEqualTo("/internal/v1/refunds/" + refundId);
		assertToken("refunds.read");

		REPLY.set(new Reply(404, "", false));
		assertThatThrownBy(() -> walletRefundClient.findRefund(refundId))
				.isInstanceOf(HttpClientErrorException.NotFound.class);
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
		assertThatThrownBy(() -> transactionTemplate.execute(status -> walletPostingService.reconcile(paymentId)))
				.isInstanceOf(IllegalTransactionStateException.class);
		assertThatThrownBy(() -> transactionTemplate.execute(status -> refundService.reconcile(UUID.randomUUID())))
				.isInstanceOf(IllegalTransactionStateException.class);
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
