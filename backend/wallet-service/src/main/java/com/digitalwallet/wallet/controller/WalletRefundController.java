package com.digitalwallet.wallet.controller;

import com.digitalwallet.wallet.dto.WalletRefundRequest;
import com.digitalwallet.wallet.dto.WalletRefundResponse;
import com.digitalwallet.wallet.service.WalletRefundService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WalletRefundController {

	private final WalletRefundService walletRefundService;

	public WalletRefundController(WalletRefundService walletRefundService) {
		this.walletRefundService = walletRefundService;
	}

	@PostMapping("/internal/v1/refunds")
	public WalletRefundResponse postRefund(@Valid @RequestBody WalletRefundRequest request) {
		return WalletRefundResponse.from(walletRefundService.process(request.refundId(), request.paymentId()));
	}
}
