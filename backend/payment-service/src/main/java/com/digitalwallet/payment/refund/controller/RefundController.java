package com.digitalwallet.payment.refund.controller;

import java.io.IOException;
import java.util.UUID;

import com.digitalwallet.payment.refund.dto.RefundResponse;
import com.digitalwallet.payment.refund.enums.RefundStatus;
import com.digitalwallet.payment.refund.service.RefundService;
import com.digitalwallet.payment.web.IdempotencyKeyHeader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/payments/{paymentId}/refunds")
public class RefundController {

	private final RefundService refundService;

	public RefundController(RefundService refundService) {
		this.refundService = refundService;
	}

	@PostMapping
	public ResponseEntity<RefundResponse> submit(@PathVariable UUID paymentId, @AuthenticationPrincipal Jwt jwt,
			HttpServletRequest request) throws IOException {
		if (request.getInputStream().read() != -1) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A full refund requires an empty body.");
		}
		UUID idempotencyKey = IdempotencyKeyHeader.parse(request);
		var submission = refundService.submit(paymentId, UUID.fromString(jwt.getSubject()), idempotencyKey);
		var response = RefundResponse.from(submission);
		if (response.status() == RefundStatus.PENDING) {
			return ResponseEntity.accepted().body(response);
		}
		return ResponseEntity.status(submission.created() ? HttpStatus.CREATED : HttpStatus.OK).body(response);
	}
}
