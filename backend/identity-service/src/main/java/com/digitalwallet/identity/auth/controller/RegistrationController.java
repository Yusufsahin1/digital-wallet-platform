package com.digitalwallet.identity.auth.controller;

import com.digitalwallet.identity.auth.dto.RegistrationRequest;
import com.digitalwallet.identity.auth.dto.RegistrationResponse;
import com.digitalwallet.identity.auth.service.RegistrationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RegistrationController {

	private final RegistrationService registrationService;

	public RegistrationController(RegistrationService registrationService) {
		this.registrationService = registrationService;
	}

	@PostMapping("/api/v1/auth/register/customer")
	@ResponseStatus(HttpStatus.CREATED)
	public RegistrationResponse register(@Valid @RequestBody RegistrationRequest request) {
		return registrationService.register(request);
	}

	@PostMapping("/api/v1/auth/register/merchant")
	@ResponseStatus(HttpStatus.CREATED)
	public RegistrationResponse registerMerchant(@Valid @RequestBody RegistrationRequest request) {
		return registrationService.registerMerchant(request);
	}
}
