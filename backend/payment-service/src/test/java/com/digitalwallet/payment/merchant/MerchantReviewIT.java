package com.digitalwallet.payment.merchant;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.digitalwallet.payment.merchant.dto.ApplicationRequest;
import com.digitalwallet.payment.merchant.service.MerchantApplicationService;
import com.digitalwallet.payment.merchant.service.MerchantCodeGenerator;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
class MerchantReviewIT {

	private static final String PATH = "/api/v1/admin/merchant-applications";
	private static final String REASON = "{\"reason\":\"  Missing details  \"}";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MerchantApplicationService applications;

	@MockitoBean
	private JwtDecoder decoder;

	@MockitoSpyBean
	private MerchantCodeGenerator codes;

	private final UUID owner = UUID.randomUUID();
	private final UUID other = UUID.randomUUID();
	private final UUID admin = UUID.randomUUID();
	private final UUID reviewer = UUID.randomUUID();
	private UUID id;

	@BeforeEach
	void setup() {
		token("admin", admin, "ADMIN");
		token("reviewer", reviewer, "ADMIN");
		token("merchant", owner, "MERCHANT");
		token("customer", UUID.randomUUID(), "CUSTOMER");
		id = submit(owner);
	}

	private void token(String token, UUID user, String role) {
		when(decoder.decode(token)).thenReturn(Jwt.withTokenValue(token).header("alg", "RS256")
				.subject(user.toString()).claim("role", role).build());
	}

	private UUID submit(UUID user) {
		return applications.submit(user, new ApplicationRequest("Cafe", "Tea")).id();
	}

	@AfterEach
	void cleanup() {
		jdbc.update("delete from merchants where user_id in (?,?)", owner, other);
		jdbc.update("delete from merchant_applications where user_id in (?,?)", owner, other);
	}

	private ResultActions decide(UUID application, String action, String token, String body) throws Exception {
		return mvc.perform(post(PATH + "/" + application + "/" + action).header("Authorization", "Bearer " + token)
				.contentType("application/json").content(body));
	}

	private ResultActions list(String token, String query) throws Exception {
		return mvc.perform(get(PATH + query).header("Authorization", "Bearer " + token));
	}

	@Test
	void requiresAdminAndValidInput() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
		for (String token : List.of("merchant", "customer")) {
			list(token, "").andExpect(status().isForbidden());
			decide(id, "approve", token, "").andExpect(status().isForbidden());
			decide(id, "reject", token, REASON).andExpect(status().isForbidden());
		}
		for (String body : List.of("{}", "{\"reason\":\" \"}", "{\"reason\":\"" + "a".repeat(501) + "\"}",
				"{\"reason\":\"no\",\"reviewedBy\":\"fake\"}")) {
			decide(id, "reject", "admin", body).andExpect(status().isBadRequest());
		}
		decide(id, "approve", "admin", "{}").andExpect(status().isBadRequest());
		decide(UUID.randomUUID(), "approve", "admin", "").andExpect(status().isNotFound());
		list("admin", "?size=101").andExpect(status().isBadRequest());
		list("admin", "?page=-1").andExpect(status().isBadRequest());
		assertPending();
	}

	@Test
	void pagesPendingOnlyAndAllowsFreshApplicationAfterRejection() throws Exception {
		UUID second = submit(other);
		list("admin", "?size=1").andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].id").value(id.toString()))
				.andExpect(jsonPath("$.hasNext").value(true));
		list("admin", "?size=1&page=1").andExpect(jsonPath("$.items[0].id").value(second.toString()));
		decide(id, "reject", "admin", REASON).andExpect(status().isNoContent());
		assertThat(applications.current(owner).rejectionReason()).isEqualTo("Missing details");
		assertReviewer(admin);
		decide(id, "reject", "admin", REASON).andExpect(status().isConflict());
		decide(id, "approve", "admin", "").andExpect(status().isConflict());
		list("admin", "").andExpect(jsonPath("$.items.length()").value(1));
		UUID next = submit(owner);
		assertThat(next).isNotEqualTo(id);
		decide(next, "approve", "reviewer", "").andExpect(status().isNoContent());
		assertThat(applications.current(owner).merchantCode()).matches("MRC-[0-9]{8}");
		decide(next, "approve", "admin", "").andExpect(status().isConflict());
		decide(next, "reject", "admin", REASON).andExpect(status().isConflict());
		list("admin", "").andExpect(jsonPath("$.items.length()").value(1));
	}

	@Test
	void rollsBackExhaustedCollisionsThenRetriesWithAFreshCode() throws Exception {
		UUID existing = submit(other);
		decide(existing, "approve", "admin", "").andExpect(status().isNoContent());
		String taken = applications.current(other).merchantCode();
		doReturn(taken).when(codes).generate();
		decide(id, "approve", "admin", "").andExpect(status().isServiceUnavailable());
		verify(codes, times(4)).generate();
		assertPending();
		String available = taken.equals("MRC-00000001") ? "MRC-00000002" : "MRC-00000001";
		doReturn(taken, available).when(codes).generate();
		decide(id, "approve", "reviewer", "").andExpect(status().isNoContent());
		assertReviewer(reviewer);
		assertThat(applications.current(owner).merchantCode()).isEqualTo(available);
		assertThat(applications.current(other).merchantCode()).isEqualTo(taken);
	}

	@Test
	void competingDecisionsCommitExactlyOneResult() throws Exception {
		var start = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var approval = executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				return decide(id, "approve", "admin", "").andReturn().getResponse().getStatus();
			});
			var rejection = executor.submit(() -> {
				start.await(10, TimeUnit.SECONDS);
				return decide(id, "reject", "reviewer", REASON).andReturn().getResponse().getStatus();
			});
			int result = approval.get(15, TimeUnit.SECONDS);
			assertThat(List.of(result, rejection.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(204, 409);
			boolean approved = result == 204;
			assertReviewer(approved ? admin : reviewer);
			assertThat(applications.current(owner).status().name()).isEqualTo(approved ? "APPROVED" : "REJECTED");
			assertThat(profileCount()).isEqualTo(approved ? 1 : 0);
		}
	}

	private int profileCount() {
		return jdbc.queryForObject("select count(*) from merchants where user_id=?", Integer.class, owner);
	}

	private void assertPending() {
		assertThat(profileCount()).isZero();
		assertThat(jdbc.queryForObject("""
				select count(*) from merchant_applications where id=? and status='PENDING'
				and reviewed_by is null and reviewed_at is null
				""", Integer.class, id)).isOne();
	}

	private void assertReviewer(UUID expected) {
		assertThat(jdbc.queryForObject("""
				select reviewed_by from merchant_applications where id=? and reviewed_at is not null
				""", UUID.class, id)).isEqualTo(expected);
	}
}
