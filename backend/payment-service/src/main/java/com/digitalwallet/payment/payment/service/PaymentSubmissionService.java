package com.digitalwallet.payment.payment.service;

import java.util.UUID;

import com.digitalwallet.payment.merchant.repository.MerchantRepository;
import com.digitalwallet.payment.payment.dto.PaymentRequest;
import com.digitalwallet.payment.payment.dto.PaymentResponse;
import com.digitalwallet.payment.payment.dto.PaymentSubmission;
import com.digitalwallet.payment.payment.entity.Payment;
import com.digitalwallet.payment.payment.repository.PaymentRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentSubmissionService {

	private final PaymentRepository paymentRepository;
	private final MerchantRepository merchantRepository;
	private final WalletPostingService walletPostingService;

	public PaymentSubmissionService(PaymentRepository paymentRepository, MerchantRepository merchantRepository,
			WalletPostingService walletPostingService) {
		this.paymentRepository = paymentRepository;
		this.merchantRepository = merchantRepository;
		this.walletPostingService = walletPostingService;
	}

	@Transactional(propagation = Propagation.NEVER)
	public PaymentSubmission submit(UUID customerId, UUID idempotencyKey, PaymentRequest request) {
		if (request.amount().stripTrailingZeros().scale() > 2) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment amount must be in whole kurus.");
		}
		var merchantId = merchantRepository.findIdByCode(request.merchantCode());
		var existing = paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
		if (existing.isPresent()) {
			return replay(existing.get(), merchantId.orElse(null), request);
		}

		UUID recipient = merchantId.orElseThrow(() ->
				new ResponseStatusException(HttpStatus.NOT_FOUND, "Merchant code not found."));
		Payment payment;
		try {
			// The repository commits the new PENDING payment before the Wallet call.
			payment = paymentRepository.saveAndFlush(Payment.create(customerId, recipient, request.amount(), idempotencyKey));
		} catch (DataIntegrityViolationException exception) {
			if (!(exception.getCause() instanceof ConstraintViolationException violation)
					|| !"payments_customer_request_unique".equals(violation.getConstraintName())) {
				throw exception;
			}
			Payment winner = paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey)
					.orElseThrow();
			return replay(winner, recipient, request);
		}

		walletPostingService.post(payment.getId());
		Payment current = paymentRepository.findById(payment.getId()).orElseThrow();
		return new PaymentSubmission(PaymentResponse.from(current, request.merchantCode()), true);
	}

	private PaymentSubmission replay(Payment payment, UUID merchantId, PaymentRequest request) {
		if (!payment.getMerchantId().equals(merchantId) || payment.getAmount().compareTo(request.amount()) != 0) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment key already used with different data.");
		}
		return new PaymentSubmission(PaymentResponse.from(payment, request.merchantCode()), false);
	}
}
