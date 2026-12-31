package com.digitalwallet.payment.payment.controller;

import java.util.Enumeration;
import java.util.UUID;

import com.digitalwallet.payment.payment.dto.PaymentRequest;
import com.digitalwallet.payment.payment.dto.PaymentResponse;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.service.PaymentSubmissionService;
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
import org.springframework.web.server.ResponseStatusException;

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
		UUID idempotencyKey = parseKey(servletRequest.getHeaders("Idempotency-Key"));
		var submission = paymentSubmissionService.submit(UUID.fromString(jwt.getSubject()), idempotencyKey, request);
		if (submission.payment().status() == PaymentStatus.PENDING) {
			return ResponseEntity.accepted().body(submission.payment());
		}
		return ResponseEntity.status(submission.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.body(submission.payment());
	}

	private static UUID parseKey(Enumeration<String> values) {
		if (values.hasMoreElements()) {
			String value = values.nextElement();
			if (!values.hasMoreElements()
					&& value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
				return UUID.fromString(value);
			}
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide one UUID in the Idempotency-Key header.");
	}
}
