package com.digitalwallet.wallet.controller;

import com.digitalwallet.wallet.dto.WalletRefundRequest;
import com.digitalwallet.wallet.dto.WalletRefundResult;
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
	public WalletRefundResult postRefund(@Valid @RequestBody WalletRefundRequest request) {
		return WalletRefundResult.from(walletRefundService.process(request.refundId(), request.paymentId()));
	}
}
