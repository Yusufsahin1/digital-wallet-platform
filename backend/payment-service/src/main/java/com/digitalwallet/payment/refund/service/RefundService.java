package com.digitalwallet.payment.refund.service;

import java.io.IOException;
import java.util.UUID;

import com.digitalwallet.payment.merchant.repository.MerchantRepository;
import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.repository.PaymentRepository;
import com.digitalwallet.payment.refund.client.WalletRefundClient;
import com.digitalwallet.payment.refund.dto.RefundSubmission;
import com.digitalwallet.payment.refund.dto.WalletRefundRequest;
import com.digitalwallet.payment.refund.dto.WalletRefundResponse;
import com.digitalwallet.payment.refund.entity.Refund;
import com.digitalwallet.payment.refund.enums.RefundStatus;
import com.digitalwallet.payment.refund.repository.RefundRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RefundService {

	private final PaymentRepository paymentRepository;
	private final MerchantRepository merchantRepository;
	private final RefundRepository refundRepository;
	private final WalletRefundClient walletRefundClient;
	private final TransactionTemplate transactionTemplate;

	public RefundService(PaymentRepository paymentRepository, MerchantRepository merchantRepository,
			RefundRepository refundRepository, WalletRefundClient walletRefundClient,
			TransactionTemplate transactionTemplate) {
		this.paymentRepository = paymentRepository;
		this.merchantRepository = merchantRepository;
		this.refundRepository = refundRepository;
		this.walletRefundClient = walletRefundClient;
		this.transactionTemplate = transactionTemplate;
	}

	@Transactional(propagation = Propagation.NEVER)
	public RefundSubmission submit(UUID paymentId, UUID merchantUserId, UUID idempotencyKey) {
		RefundSubmission submission = transactionTemplate.execute(
				transaction -> begin(paymentId, merchantUserId, idempotencyKey));
		if (!submission.created()) {
			return submission;
		}

		return resolve(new WalletRefundRequest(submission.id(), paymentId), false);
	}

	@Transactional(propagation = Propagation.NEVER)
	public RefundStatus reconcile(UUID refundId) {
		Refund refund = refundRepository.findById(refundId).orElseThrow();
		if (refund.getStatus() != RefundStatus.PENDING) {
			return refund.getStatus();
		}
		return resolve(new WalletRefundRequest(refundId, refund.getPaymentId()), true).status();
	}

	private RefundSubmission resolve(WalletRefundRequest request, boolean lookupFirst) {
		UUID refundId = request.refundId();
		UUID paymentId = request.paymentId();
		WalletRefundResponse result;
		try {
			result = lookupFirst ? lookupOrPost(request) : walletRefundClient.postRefund(request);
		} catch (RestClientException exception) {
			if (!(exception instanceof ResourceAccessException || exception instanceof HttpServerErrorException)
					&& !exception.contains(IOException.class)) {
				throw exception;
			}
			// Wallet may have committed before losing the reply.
			Refund current = refundRepository.findById(refundId).orElseThrow();
			Payment payment = paymentRepository.findById(paymentId).orElseThrow();
			return RefundSubmission.from(current, payment, !lookupFirst);
		}
		if (result == null) {
			throw new IllegalStateException("Missing Wallet refund result");
		}
		result.validateFor(refundId);
		return transactionTemplate.execute(transaction -> settle(paymentId, refundId, result, !lookupFirst));
	}

	private WalletRefundResponse lookupOrPost(WalletRefundRequest request) {
		try {
			return walletRefundClient.findRefund(request.refundId());
		} catch (HttpClientErrorException.NotFound missing) {
			return walletRefundClient.postRefund(request);
		}
	}

	private RefundSubmission begin(UUID paymentId, UUID merchantUserId, UUID idempotencyKey) {
		Payment payment = lockPayment(paymentId);
		if (merchantRepository.findUserIdById(payment.getMerchantId()).filter(merchantUserId::equals).isEmpty()) {
			throw paymentNotFound();
		}
		var existing = refundRepository.findByPaymentIdAndIdempotencyKey(paymentId, idempotencyKey);
		if (existing.isPresent()) {
			return RefundSubmission.from(existing.get(), payment, false);
		}
		if (payment.getStatus() != PaymentStatus.COMPLETED) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment is not eligible for a new refund.");
		}
		payment.startRefund();
		Refund refund = refundRepository.saveAndFlush(new Refund(paymentId, idempotencyKey));
		return RefundSubmission.from(refund, payment, true);
	}

	private RefundSubmission settle(UUID paymentId, UUID refundId, WalletRefundResponse result, boolean created) {
		Payment payment = lockPayment(paymentId);
		Refund refund = refundRepository.findById(refundId).orElseThrow();
		if (refund.getStatus() == RefundStatus.PENDING) {
			if (result.status() == RefundStatus.COMPLETED) {
				refund.complete(result.transactionId());
				payment.completeRefund();
			} else {
				refund.fail(result.failureReason());
				payment.failRefund();
			}
		}
		return RefundSubmission.from(refund, payment, created);
	}

	private Payment lockPayment(UUID paymentId) {
		return paymentRepository.findForSettlementById(paymentId).orElseThrow(RefundService::paymentNotFound);
	}

	private static ResponseStatusException paymentNotFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found.");
	}
}
