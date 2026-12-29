package com.digitalwallet.payment.merchant.controller;

import java.net.URI;
import java.util.UUID;

import com.digitalwallet.payment.merchant.dto.ApplicationRequest;
import com.digitalwallet.payment.merchant.dto.ApplicationResponse;
import com.digitalwallet.payment.merchant.service.MerchantApplicationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/merchant-applications")
public class MerchantApplicationController {

	private final MerchantApplicationService applicationService;

	public MerchantApplicationController(MerchantApplicationService applicationService) {
		this.applicationService = applicationService;
	}

	@PostMapping
	public ResponseEntity<ApplicationResponse> submit(@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody ApplicationRequest request) {
		var response = applicationService.submit(UUID.fromString(jwt.getSubject()), request);
		return ResponseEntity.created(URI.create("/api/v1/merchant-applications/me")).body(response);
	}

	@GetMapping("/me")
	public ApplicationResponse current(@AuthenticationPrincipal Jwt jwt) {
		return applicationService.current(UUID.fromString(jwt.getSubject()));
	}
}
