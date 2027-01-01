package com.digitalwallet.wallet.controller;

import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletPaymentRequest;
import com.digitalwallet.wallet.dto.WalletPaymentResponse;
import com.digitalwallet.wallet.service.WalletPaymentService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/payments")
public class WalletPaymentController {

	private final WalletPaymentService walletPaymentService;

	public WalletPaymentController(WalletPaymentService walletPaymentService) {
		this.walletPaymentService = walletPaymentService;
	}

	@PostMapping
	public WalletPaymentResponse postPayment(@Valid @RequestBody WalletPaymentRequest request) {
		return WalletPaymentResponse.from(walletPaymentService.process(request.paymentId(), request.customerId(),
				request.merchantUserId(), request.amount(), request.currency()));
	}

	@GetMapping("/{paymentId}")
	public ResponseEntity<WalletPaymentResponse> findPayment(@PathVariable UUID paymentId) {
		return ResponseEntity.of(walletPaymentService.findResult(paymentId).map(WalletPaymentResponse::from));
	}
}
