package com.digitalwallet.payment.refund.client;

import com.digitalwallet.payment.refund.dto.WalletRefundRequest;
import com.digitalwallet.payment.refund.dto.WalletRefundResponse;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PostExchange;

public interface WalletRefundClient {

	@PostExchange("/internal/v1/refunds")
	WalletRefundResponse postRefund(@RequestBody WalletRefundRequest request);
}
