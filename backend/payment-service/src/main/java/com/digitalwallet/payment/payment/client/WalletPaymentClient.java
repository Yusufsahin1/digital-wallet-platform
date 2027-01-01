package com.digitalwallet.payment.payment.client;

import java.util.UUID;

import com.digitalwallet.payment.payment.dto.WalletPaymentRequest;
import com.digitalwallet.payment.payment.dto.WalletPaymentResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

@HttpExchange("/internal/v1/payments")
public interface WalletPaymentClient {

	@PostExchange
	WalletPaymentResponse postPayment(@RequestBody WalletPaymentRequest request);

	@GetExchange("/{paymentId}")
	WalletPaymentResponse findPayment(@PathVariable UUID paymentId);
}
