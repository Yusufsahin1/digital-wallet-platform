package com.digitalwallet.payment.merchant.controller;

import java.io.IOException;
import java.util.UUID;

import com.digitalwallet.payment.merchant.dto.PendingApplicationsResponse;
import com.digitalwallet.payment.merchant.dto.RejectionRequest;
import com.digitalwallet.payment.merchant.service.MerchantReviewService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/merchant-applications")
public class MerchantReviewController {

	private final MerchantReviewService reviewService;

	public MerchantReviewController(MerchantReviewService reviewService) {
		this.reviewService = reviewService;
	}

	@GetMapping
	public PendingApplicationsResponse pending(@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		if (page < 0 || page > 1_000_000 || size < 1 || size > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page or size.");
		}
		var applications = reviewService.pending(page, size);
		return new PendingApplicationsResponse(applications.getContent(), page, size, applications.hasNext());
	}

	@PostMapping("/{id}/approve")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt, HttpServletRequest request)
			throws IOException {
		if (request.getInputStream().read() != -1) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Approval requires an empty body.");
		}
		reviewService.approve(id, UUID.fromString(jwt.getSubject()));
	}

	@PostMapping("/{id}/reject")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void reject(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody RejectionRequest request) {
		reviewService.reject(id, UUID.fromString(jwt.getSubject()), request.reason());
	}
}
