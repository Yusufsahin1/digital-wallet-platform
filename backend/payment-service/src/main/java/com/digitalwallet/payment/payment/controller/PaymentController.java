package com.digitalwallet.payment.payment.controller;

import java.util.UUID;

import com.digitalwallet.payment.payment.dto.PaymentHistoryResponse;
import com.digitalwallet.payment.payment.dto.PaymentRequest;
import com.digitalwallet.payment.payment.dto.PaymentResponse;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.service.PaymentService;
import com.digitalwallet.payment.web.IdempotencyKeyHeader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

	private final PaymentService paymentService;

	public PaymentController(PaymentService paymentService) {
		this.paymentService = paymentService;
	}

	@GetMapping
	public PaymentHistoryResponse history(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		if (page < 0 || page > 1_000_000 || size < 1 || size > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid page or size.");
		}
		var payments = paymentService.history(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("role"), page, size);
		return new PaymentHistoryResponse(payments.getContent(), page, size, payments.hasNext());
	}

	@PostMapping
	public ResponseEntity<PaymentResponse> submit(@AuthenticationPrincipal Jwt jwt, HttpServletRequest servletRequest,
			@Valid @RequestBody PaymentRequest request) {
		UUID idempotencyKey = IdempotencyKeyHeader.parse(servletRequest);
		var submission = paymentService.submit(UUID.fromString(jwt.getSubject()), idempotencyKey, request);
		if (submission.payment().status() == PaymentStatus.PENDING) {
			return ResponseEntity.accepted().body(submission.payment());
		}
		return ResponseEntity.status(submission.created() ? HttpStatus.CREATED : HttpStatus.OK)
				.body(submission.payment());
	}

}
