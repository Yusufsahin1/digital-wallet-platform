package com.digitalwallet.payment.payment.controller;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.digitalwallet.payment.payment.client.WalletPaymentClient;
import com.digitalwallet.payment.payment.dto.WalletPaymentRequest;
import com.digitalwallet.payment.payment.dto.WalletPaymentResponse;
import com.digitalwallet.payment.payment.repository.PaymentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.ResourceAccessException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=${PAYMENT_TEST_DB_URL}",
		"spring.datasource.password=${PAYMENT_TEST_DB_PASSWORD}"
})
@AutoConfigureMockMvc
class PaymentSubmissionIT {

	private static final String PATH = "/api/v1/payments";
	private static final String BODY = """
			{"merchantCode":"MRC-12345678","amount":10.00}
			""";

	@Autowired private MockMvc mvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PaymentRepository paymentRepository;
	@MockitoBean private JwtDecoder decoder;
	@MockitoBean private WalletPaymentClient walletPaymentClient;

	private final UUID customer = UUID.randomUUID();
	private final UUID other = UUID.randomUUID();
	private final UUID merchant = UUID.randomUUID();
	private final UUID merchantUser = UUID.randomUUID();
	private final UUID application = UUID.randomUUID();
	private final UUID key = UUID.randomUUID();

	@BeforeEach
	void prepare() {
		token("customer", customer, "CUSTOMER");
		token("another", other, "CUSTOMER");
		token("merchant", merchantUser, "MERCHANT");
		token("admin", UUID.randomUUID(), "ADMIN");
		jdbc.update("""
				insert into merchant_applications
				(id,user_id,business_name,business_description,status,reviewed_by,reviewed_at)
				values (?,?,'Cafe','Coffee','APPROVED',?,now())
				""", application, merchantUser, UUID.randomUUID());
		jdbc.update("insert into merchants(id,user_id,application_id,merchant_code,business_name) values (?,?,?,'MRC-12345678','Cafe')",
				merchant, merchantUser, application);
	}

	@AfterEach
	void cleanRecords() {
		jdbc.update("delete from payments where merchant_id=?", merchant);
		jdbc.update("delete from merchants where id=?", merchant);
		jdbc.update("delete from merchant_applications where id=?", application);
	}

	@Test
	void restrictsHistoryToTheAuthenticatedPartyAndPagesByNewestFirst() throws Exception {
		completeWalletPayments();
		submit(BODY).andExpect(status().isCreated());
		mvc.perform(request("another", BODY, key)).andExpect(status().isCreated());
		UUID first = paymentRepository.findByCustomerIdAndIdempotencyKey(customer, key).orElseThrow().getId();
		UUID second = paymentRepository.findByCustomerIdAndIdempotencyKey(other, key).orElseThrow().getId();
		jdbc.update("update payments set created_at = created_at - interval '1 hour' where id = ?", first);

		mvc.perform(get(PATH).header("Authorization", "Bearer customer").param("customerId", other.toString()))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].id").value(first.toString()))
				.andExpect(jsonPath("$.items[0].merchantCode").value("MRC-12345678"))
				.andExpect(jsonPath("$.items[0].idempotencyKey").doesNotExist());
		mvc.perform(get(PATH).header("Authorization", "Bearer merchant").param("size", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].id").value(second.toString()))
				.andExpect(jsonPath("$.items[0].customerId").doesNotExist())
				.andExpect(jsonPath("$.hasNext").value(true));
		mvc.perform(get(PATH).header("Authorization", "Bearer merchant").param("size", "1").param("page", "1"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(first.toString()))
				.andExpect(jsonPath("$.hasNext").value(false));
		token("unrelated", merchant, "MERCHANT");
		mvc.perform(get(PATH).header("Authorization", "Bearer unrelated"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
		verify(walletPaymentClient, times(2)).postPayment(any());
	}

	@Test
	void rejectsUnauthorizedHistoryAndInvalidPagination() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		mvc.perform(get(PATH).header("Authorization", "Bearer admin")).andExpect(status().isForbidden());
		for (String query : List.of("page=-1", "page=1000001", "size=0", "size=101")) {
			mvc.perform(get(PATH + "?" + query).header("Authorization", "Bearer customer"))
					.andExpect(status().isBadRequest());
		}
		verifyNoInteractions(walletPaymentClient);
	}

	@Test
	void validatesCustomerRoleHeaderMerchantAndAmountBeforePosting() throws Exception {
		mvc.perform(post(PATH)).andExpect(status().isUnauthorized());
		for (String token : List.of("merchant", "admin")) {
			mvc.perform(request(token, BODY, key)).andExpect(status().isForbidden());
		}
		mvc.perform(post(PATH).header("Authorization", "Bearer customer")
				.contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
		mvc.perform(request("customer", BODY, key).header("Idempotency-Key", UUID.randomUUID()))
				.andExpect(status().isBadRequest());
		mvc.perform(post(PATH).header("Authorization", "Bearer customer").header("Idempotency-Key", "1-2-3-4-5")
				.contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
		for (String body : List.of(BODY.replace("10.00", "0"), BODY.replace("10.00", "50000.01"),
				BODY.replace("10.00", "10.001"), BODY.replace("10.00", "\"10.00\""),
				BODY.replace("}", ",\"customerId\":\"fake\"}"), BODY.replace("MRC-12345678", "invalid"))) {
			submit(body).andExpect(status().isBadRequest());
		}
		submit(BODY.replace("MRC-12345678", "MRC-00000000")).andExpect(status().isNotFound());
		verifyNoInteractions(walletPaymentClient);
		assertThat(paymentCount()).isZero();
	}

	@Test
	void replaysPaymentByCustomerAndKeyAndRejectsChangedData() throws Exception {
		completeWalletPayments();
		submit(BODY).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.currency").value("TRY")).andExpect(jsonPath("$.customerId").doesNotExist());
		UUID id = paymentRepository.findByCustomerIdAndIdempotencyKey(customer, key).orElseThrow().getId();
		submit(BODY.replace("10.00", "10.000")).andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(id.toString()));
		submit(BODY.replace("10.00", "20.00")).andExpect(status().isConflict());
		submit(BODY.replace("MRC-12345678", "MRC-00000000")).andExpect(status().isConflict());
		mvc.perform(request("another", BODY, key)).andExpect(status().isCreated());
		assertThat(paymentCount()).isEqualTo(2);
		verify(walletPaymentClient, times(2)).postPayment(any());
	}

	@Test
	void replaysPendingAfterTimeoutWithoutCallingWalletAgain() throws Exception {
		when(walletPaymentClient.postPayment(any())).thenThrow(new ResourceAccessException("Read timed out"));
		submit(BODY).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"));
		UUID id = paymentRepository.findByCustomerIdAndIdempotencyKey(customer, key).orElseThrow().getId();
		submit(BODY).andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(id.toString()));
		assertThat(paymentCount()).isOne();
		verify(walletPaymentClient).postPayment(any());
	}

	@Test
	void returnsDefinitiveFailureAsTheResultOfACreatedPayment() throws Exception {
		when(walletPaymentClient.postPayment(any())).thenAnswer(invocation -> {
			WalletPaymentRequest request = invocation.getArgument(0);
			return new WalletPaymentResponse(request.paymentId(), null, WalletPaymentResponse.Status.FAILED,
					"INSUFFICIENT_FUNDS");
		});
		submit(BODY).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("FAILED"))
				.andExpect(jsonPath("$.failureReason").value("INSUFFICIENT_FUNDS"));
		submit(BODY).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"));
		verify(walletPaymentClient).postPayment(any());
	}

	@Test
	void concurrentDuplicatesCreateOnePaymentAndMakeOneWalletCall() throws Exception {
		completeWalletPayments();
		var start = new CyclicBarrier(2);
		try (var pool = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> post = () -> {
				start.await(10, TimeUnit.SECONDS);
				return submit(BODY).andReturn().getResponse().getStatus();
			};
			var first = pool.submit(post);
			var second = pool.submit(post);
			assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsOnlyOnce(201).allMatch(code -> code == 201 || code == 200 || code == 202);
		}
		assertThat(paymentCount()).isOne();
		verify(walletPaymentClient).postPayment(any());
	}

	private void completeWalletPayments() {
		when(walletPaymentClient.postPayment(any())).thenAnswer(invocation -> {
			WalletPaymentRequest request = invocation.getArgument(0);
			assertThat(request.merchantUserId()).isEqualTo(merchantUser);
			assertThat(request.amount()).isEqualByComparingTo(BigDecimal.TEN);
			assertThat(paymentRepository.findById(request.paymentId())).isPresent();
			return new WalletPaymentResponse(request.paymentId(), UUID.randomUUID(), WalletPaymentResponse.Status.COMPLETED, null);
		});
	}

	private void token(String bearer, UUID id, String role) {
		when(decoder.decode(bearer)).thenReturn(Jwt.withTokenValue(bearer).header("alg", "RS256")
				.subject(id.toString()).claim("role", role).build());
	}

	private MockHttpServletRequestBuilder request(String token, String body, UUID idempotencyKey) {
		return post(PATH).header("Authorization", "Bearer " + token).header("Idempotency-Key", idempotencyKey)
				.contentType("application/json").content(body);
	}

	private ResultActions submit(String body) throws Exception {
		return mvc.perform(request("customer", body, key));
	}

	private int paymentCount() {
		return jdbc.queryForObject("select count(*) from payments where merchant_id=?", Integer.class, merchant);
	}
}
