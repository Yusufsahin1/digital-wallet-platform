package com.digitalwallet.identity.config;

import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.service.RegistrationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrap implements ApplicationRunner {

	private final RegistrationService registrationService;
	private final RegistrationRequest credentials;

	public AdminBootstrap(RegistrationService registrationService,
			@Value("${identity.admin.email:}") String email,
			@Value("${identity.admin.password:}") String password) {
		this.registrationService = registrationService;
		this.credentials = new RegistrationRequest(email, password);
	}

	@Override
	public void run(ApplicationArguments args) {
		if (credentials.email().isEmpty() && credentials.password().isEmpty()) {
			return;
		}
		registrationService.provisionAdmin(credentials);
	}
}
