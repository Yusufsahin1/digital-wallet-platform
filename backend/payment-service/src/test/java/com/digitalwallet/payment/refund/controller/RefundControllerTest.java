package com.digitalwallet.payment.refund.controller;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.payment.config.SecurityConfig;
import com.digitalwallet.payment.refund.dto.RefundSubmission;
import com.digitalwallet.payment.refund.enums.RefundStatus;
import com.digitalwallet.payment.refund.service.RefundService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RefundController.class)
@Import({SecurityConfig.class, RefundControllerTest.TestSecurityConfiguration.class})
class RefundControllerTest {

	@TestConfiguration(proxyBeanMethods = false)
	@EnableWebSecurity
	static class TestSecurityConfiguration {
	}

	@Autowired private MockMvc mvc;
	@MockitoBean private JwtDecoder jwtDecoder;
	@MockitoBean private RefundService refundService;

	private final UUID paymentId = UUID.randomUUID();
	private final UUID merchantUserId = UUID.randomUUID();
	private final UUID key = UUID.randomUUID();
	private final UUID refundId = UUID.randomUUID();
	private final String path = "/api/v1/payments/" + paymentId + "/refunds";

	@BeforeEach
	void tokens() {
		token("merchant", merchantUserId, "MERCHANT");
		token("customer", UUID.randomUUID(), "CUSTOMER");
		token("admin", UUID.randomUUID(), "ADMIN");
	}

	@Test
	void requiresMerchantAndValidEmptyRequest() throws Exception {
		mvc.perform(post(path)).andExpect(status().isUnauthorized());
		mvc.perform(request("customer")).andExpect(status().isForbidden());
		mvc.perform(request("admin")).andExpect(status().isForbidden());
		mvc.perform(post(path).header("Authorization", "Bearer merchant")).andExpect(status().isBadRequest());
		mvc.perform(post(path).header("Authorization", "Bearer merchant")
				.header("Idempotency-Key", "1-2-3-4-5")).andExpect(status().isBadRequest());
		mvc.perform(request("merchant").header("Idempotency-Key", UUID.randomUUID()))
				.andExpect(status().isBadRequest());
		mvc.perform(request("merchant").contentType("application/json").content("{}"))
				.andExpect(status().isBadRequest());
		mvc.perform(post("/api/v1/payments/invalid/refunds").header("Authorization", "Bearer merchant")
				.header("Idempotency-Key", key)).andExpect(status().isBadRequest());
		verifyNoInteractions(refundService);
	}

	@Test
	void mapsNewReplayAndPendingOutcomesToHttp() throws Exception {
		when(refundService.submit(paymentId, merchantUserId, key)).thenReturn(
				submission(RefundStatus.COMPLETED, true, null), submission(RefundStatus.COMPLETED, false, null),
				submission(RefundStatus.PENDING, true, null),
				submission(RefundStatus.FAILED, true, "BALANCE_LIMIT_EXCEEDED"));
		mvc.perform(request("merchant")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(refundId.toString()))
				.andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
				.andExpect(jsonPath("$.status").value("COMPLETED"))
				.andExpect(jsonPath("$.amount").value(3.0))
				.andExpect(jsonPath("$.currency").value("TRY"))
				.andExpect(jsonPath("$.failureReason").doesNotExist())
				.andExpect(jsonPath("$.created").doesNotExist());
		mvc.perform(request("merchant")).andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(refundId.toString()));
		mvc.perform(request("merchant")).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"));
		mvc.perform(request("merchant")).andExpect(status().isCreated())
				.andExpect(jsonPath("$.failureReason").value("BALANCE_LIMIT_EXCEEDED"));
	}

	@Test
	void mapsMissingOwnedPaymentAndConflictingAttempt() throws Exception {
		when(refundService.submit(paymentId, merchantUserId, key))
				.thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found."))
				.thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not eligible for a new refund."));
		mvc.perform(request("merchant")).andExpect(status().isNotFound());
		mvc.perform(request("merchant")).andExpect(status().isConflict());
	}

	private RefundSubmission submission(RefundStatus status, boolean created, String failureReason) {
		return new RefundSubmission(refundId, paymentId, new BigDecimal("3.00"), "TRY", status, failureReason, created);
	}

	private MockHttpServletRequestBuilder request(String token) {
		return post(path).header("Authorization", "Bearer " + token).header("Idempotency-Key", key);
	}

	private void token(String value, UUID id, String role) {
		when(jwtDecoder.decode(value)).thenReturn(Jwt.withTokenValue(value).header("alg", "RS256")
				.subject(id.toString()).claim("role", role).build());
	}
}
