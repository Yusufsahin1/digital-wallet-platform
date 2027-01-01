package com.digitalwallet.wallet.controller;

import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletRefundRequest;
import com.digitalwallet.wallet.dto.WalletRefundResponse;
import com.digitalwallet.wallet.service.WalletRefundService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/refunds")
public class WalletRefundController {

	private final WalletRefundService walletRefundService;

	public WalletRefundController(WalletRefundService walletRefundService) {
		this.walletRefundService = walletRefundService;
	}

	@PostMapping
	public WalletRefundResponse postRefund(@Valid @RequestBody WalletRefundRequest request) {
		return WalletRefundResponse.from(walletRefundService.process(request.refundId(), request.paymentId()));
	}

	@GetMapping("/{refundId}")
	public ResponseEntity<WalletRefundResponse> findRefund(@PathVariable UUID refundId) {
		return ResponseEntity.of(walletRefundService.findResult(refundId).map(WalletRefundResponse::from));
	}
}
