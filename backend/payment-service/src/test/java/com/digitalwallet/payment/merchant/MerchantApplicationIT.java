package com.digitalwallet.payment.merchant;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
		"spring.datasource.url=${PAYMENT_TEST_DB_URL}",
		"spring.datasource.password=${PAYMENT_TEST_DB_PASSWORD}"
})
@AutoConfigureMockMvc
@Transactional
class MerchantApplicationIT {

	private static final String PATH = "/api/v1/merchant-applications";
	private static final String BODY = """
			{"businessName":"  Coffee Shop  ","businessDescription":"Coffee and tea"}
			""";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@MockitoBean
	private JwtDecoder decoder;

	private final UUID owner = UUID.randomUUID();

	private void authenticate(String token, UUID userId, String role) {
		when(decoder.decode(token)).thenReturn(Jwt.withTokenValue(token).header("alg", "RS256")
				.subject(userId.toString()).claim("role", role).build());
	}

	private ResultActions submit(String body) throws Exception {
		return mvc.perform(post(PATH).header("Authorization", "Bearer owner")
				.contentType("application/json").content(body));
	}

	private ResultActions current(String token) throws Exception {
		return mvc.perform(get(PATH + "/me").header("Authorization", "Bearer " + token));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mvc.perform(post(PATH)).andExpect(status().isUnauthorized());
		mvc.perform(get(PATH + "/me")).andExpect(status().isUnauthorized());
	}

	@ParameterizedTest
	@ValueSource(strings = {"CUSTOMER", "ADMIN"})
	void requiresMerchantRole(String role) throws Exception {
		authenticate("owner", owner, role);
		submit(BODY).andExpect(status().isForbidden());
		current("owner").andExpect(status().isForbidden());
	}

	@Test
	void showsOnlyTheCallersApplication() throws Exception {
		authenticate("owner", owner, "MERCHANT");
		authenticate("other", UUID.randomUUID(), "MERCHANT");
		submit(BODY).andExpect(status().isCreated()).andExpect(header().string("Location", PATH + "/me"))
				.andExpect(jsonPath("$.status").value("PENDING"))
				.andExpect(jsonPath("$.businessName").value("Coffee Shop"))
				.andExpect(jsonPath("$.merchantCode").doesNotExist());
		current("owner").andExpect(status().isOk()).andExpect(jsonPath("$.id").isNotEmpty())
				.andExpect(jsonPath("$.userId").doesNotExist());
		current("other").andExpect(status().isNotFound());
		submit(BODY).andExpect(status().isConflict());
	}

	@Test
	void rejectsInvalidOrServerManagedFields() throws Exception {
		authenticate("owner", owner, "MERCHANT");
		for (String body : List.of("{}", "{", BODY + "{}", BODY.replace("Coffee Shop", " "),
				BODY.replace("Coffee Shop", "x".repeat(151)), BODY.replace("Coffee and tea", "x".repeat(501)),
				BODY.replace("}", ",\"status\":\"APPROVED\"}"), BODY.replace("}", ",\"userId\":\"fake\"}"),
				BODY.replace("}", ",\"businessName\":\"Other\"}"), BODY.replace("\"Coffee and tea\"", "123"))) {
			submit(body).andExpect(status().isBadRequest())
					.andExpect(content().contentTypeCompatibleWith("application/problem+json"));
		}
		current("owner").andExpect(status().isNotFound());
	}

	@Test
	void retainsRejectedHistoryAndShowsCodeOnlyForApprovedProfile() throws Exception {
		authenticate("owner", owner, "MERCHANT");
		jdbc.update("""
				insert into merchant_applications (id,user_id,business_name,business_description,status,
					reviewed_by,reviewed_at,rejection_reason,created_at)
				values (?,?,'Old','Cafe','REJECTED',?,now(),'Incomplete',now() - interval '1 day')
				""", UUID.randomUUID(), owner, UUID.randomUUID());
		current("owner").andExpect(jsonPath("$.rejectionReason").value("Incomplete"));
		submit(BODY).andExpect(status().isCreated()).andExpect(jsonPath("$.rejectionReason").doesNotExist());
		jdbc.update("""
				update merchant_applications set status='APPROVED', reviewed_by=?, reviewed_at=now()
				where user_id=? and status='PENDING'
				""", UUID.randomUUID(), owner);
		jdbc.update("""
				insert into merchants (id,user_id,application_id,business_name,merchant_code)
				select ?,user_id,id,business_name,'MRC-00001234' from merchant_applications
				where user_id=? and status='APPROVED'
				""", UUID.randomUUID(), owner);
		current("owner").andExpect(jsonPath("$.status").value("APPROVED"))
				.andExpect(jsonPath("$.merchantCode").value("MRC-00001234"));
		assertThat(countApplications()).isEqualTo(2);
		submit(BODY).andExpect(status().isConflict());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void simultaneousSubmissionsCreateOnlyOneApplication() throws Exception {
		authenticate("owner", owner, "MERCHANT");
		var start = new CyclicBarrier(2);
		try (var executor = Executors.newFixedThreadPool(2)) {
			java.util.concurrent.Callable<Integer> task = () -> {
				start.await(10, TimeUnit.SECONDS);
				return submit(BODY).andReturn().getResponse().getStatus();
			};
			var first = executor.submit(task);
			var second = executor.submit(task);
			assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(201, 409);
			assertThat(countApplications()).isOne();
		} finally {
			jdbc.update("delete from merchant_applications where user_id=?", owner);
		}
	}

	private int countApplications() {
		return jdbc.queryForObject("select count(*) from merchant_applications where user_id=?", Integer.class, owner);
	}
}
