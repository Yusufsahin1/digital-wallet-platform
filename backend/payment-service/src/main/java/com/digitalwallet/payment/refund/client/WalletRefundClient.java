package com.digitalwallet.payment.refund.client;

import java.util.UUID;

import com.digitalwallet.payment.refund.dto.WalletRefundRequest;
import com.digitalwallet.payment.refund.dto.WalletRefundResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/internal/v1/refunds")
public interface WalletRefundClient {

	@PostExchange
	WalletRefundResponse postRefund(@RequestBody WalletRefundRequest request);

	@GetExchange("/{refundId}")
	WalletRefundResponse findRefund(@PathVariable UUID refundId);
}
