package com.digitalwallet.identity;

import com.digitalwallet.identity.auth.repository.RefreshSessionRepository;
import com.digitalwallet.identity.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ImportAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
class IdentityServiceApplicationTests {

	@MockitoBean
	private UserRepository users;

	@MockitoBean
	private RefreshSessionRepository refreshSessionRepository;

	@Test
	void contextLoads() {
	}

}
