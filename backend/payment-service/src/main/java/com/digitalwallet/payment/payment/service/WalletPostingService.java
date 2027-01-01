package com.digitalwallet.payment.payment.service;

import java.io.IOException;
import java.util.UUID;

import com.digitalwallet.payment.merchant.repository.MerchantRepository;
import com.digitalwallet.payment.payment.client.WalletPaymentClient;
import com.digitalwallet.payment.payment.dto.WalletPaymentRequest;
import com.digitalwallet.payment.payment.dto.WalletPaymentResponse;
import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

@Service
public class WalletPostingService {

	private final PaymentRepository paymentRepository;
	private final MerchantRepository merchantRepository;
	private final WalletPaymentClient walletPaymentClient;
	private final TransactionTemplate transactionTemplate;

	public WalletPostingService(PaymentRepository paymentRepository, MerchantRepository merchantRepository,
			WalletPaymentClient walletPaymentClient, TransactionTemplate transactionTemplate) {
		this.paymentRepository = paymentRepository;
		this.merchantRepository = merchantRepository;
		this.walletPaymentClient = walletPaymentClient;
		this.transactionTemplate = transactionTemplate;
	}

	@Transactional(propagation = Propagation.NEVER)
	public PaymentStatus post(UUID paymentId) {
		return resolve(paymentId, false);
	}

	@Transactional(propagation = Propagation.NEVER)
	public PaymentStatus reconcile(UUID paymentId) {
		return resolve(paymentId, true);
	}

	private PaymentStatus resolve(UUID paymentId, boolean lookupFirst) {
		Payment payment = paymentRepository.findById(paymentId).orElseThrow();
		if (payment.getStatus() != PaymentStatus.PENDING) {
			return payment.getStatus();
		}
		WalletPaymentResponse result;
		try {
			result = lookupFirst ? lookupOrPost(payment) : postToWallet(payment);
		} catch (RestClientException exception) {
			if (!(exception instanceof ResourceAccessException || exception instanceof HttpServerErrorException)
					&& !exception.contains(IOException.class)) {
				throw exception;
			}
			// The Wallet transaction may have committed before the reply was lost.
			return paymentRepository.findById(paymentId).orElseThrow().getStatus();
		}
		if (result == null) {
			throw new IllegalStateException("Missing Wallet payment result");
		}
		result.validateFor(paymentId);
		return transactionTemplate.execute(transaction -> settle(paymentId, result));
	}

	private WalletPaymentResponse lookupOrPost(Payment payment) {
		try {
			return walletPaymentClient.findPayment(payment.getId());
		} catch (HttpClientErrorException.NotFound missing) {
			return postToWallet(payment);
		}
	}

	private WalletPaymentResponse postToWallet(Payment payment) {
		UUID merchantUserId = merchantRepository.findUserIdById(payment.getMerchantId()).orElseThrow();
		return walletPaymentClient.postPayment(new WalletPaymentRequest(payment.getId(), payment.getCustomerId(),
				merchantUserId, payment.getAmount(), payment.getCurrency()));
	}

	private PaymentStatus settle(UUID paymentId, WalletPaymentResponse result) {
		Payment payment = paymentRepository.findForSettlementById(paymentId).orElseThrow();
		if (payment.getStatus() == PaymentStatus.PENDING) {
			switch (result.status()) {
				case COMPLETED -> payment.complete(result.transactionId());
				case FAILED -> payment.fail(result.failureReason());
			}
		}
		return payment.getStatus();
	}
}
