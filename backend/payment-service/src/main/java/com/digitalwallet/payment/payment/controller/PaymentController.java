package com.digitalwallet.payment.payment.controller;

import java.util.UUID;

import com.digitalwallet.payment.payment.dto.PaymentRequest;
import com.digitalwallet.payment.payment.dto.PaymentResponse;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.service.PaymentSubmissionService;
import com.digitalwallet.payment.web.IdempotencyKeyHeader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

	private final PaymentSubmissionService paymentSubmissionService;

	public PaymentController(PaymentSubmissionService paymentSubmissionService) {
		this.paymentSubmissionService = paymentSubmissionService;
	}

	@PostMapping
	public ResponseEntity<PaymentResponse> submit(@AuthenticationPrincipal Jwt jwt, HttpServletRequest servletRequest,
			@Valid @RequestBody PaymentRequest request) {
		UUID idempotencyKey = IdempotencyKeyHeader.parse(servletRequest);
		var submission = paymentSubmissionService.submit(UUID.fromString(jwt.getSubject()), idempotencyKey, request);
		if (submission.payment().status() == PaymentStatus.PENDING) {
			return ResponseEntity.accepted().body(submission.payment());
		}
		return ResponseEntity.status(submission.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.body(submission.payment());
	}

}
