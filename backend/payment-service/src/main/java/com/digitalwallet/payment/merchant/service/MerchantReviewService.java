package com.digitalwallet.payment.merchant.service;

import java.util.UUID;

import com.digitalwallet.payment.merchant.dto.ApplicationResponse;
import com.digitalwallet.payment.merchant.entity.MerchantApplication;
import com.digitalwallet.payment.merchant.repository.MerchantApplicationRepository;
import com.digitalwallet.payment.merchant.repository.MerchantRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MerchantReviewService {

	private static final int MAX_ATTEMPTS = 3;

	private final MerchantApplicationRepository applicationRepository;
	private final MerchantRepository merchantRepository;
	private final MerchantCodeGenerator codeGenerator;
	private final TransactionTemplate approvalTransaction;

	public MerchantReviewService(MerchantApplicationRepository applicationRepository,
			MerchantRepository merchantRepository, MerchantCodeGenerator codeGenerator,
			PlatformTransactionManager transactionManager) {
		this.applicationRepository = applicationRepository;
		this.merchantRepository = merchantRepository;
		this.codeGenerator = codeGenerator;
		approvalTransaction = new TransactionTemplate(transactionManager);
		approvalTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	@Transactional(readOnly = true)
	public Slice<ApplicationResponse> pending(int page, int size) {
		return applicationRepository.findPending(PageRequest.of(page, size));
	}

	public void approve(UUID applicationId, UUID adminId) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				approvalTransaction.executeWithoutResult(transaction -> {
					var application = lockApplication(applicationId);
					merchantRepository.saveAndFlush(application.approve(adminId, codeGenerator.generate()));
				});
				return;
			} catch (DataIntegrityViolationException exception) {
				// A failed insert aborts the transaction. Lock and check the application again on retry.
				if (!(exception.getCause() instanceof ConstraintViolationException violation)
						|| !"merchants_code_unique".equals(violation.getConstraintName())) {
					throw exception;
				}
			}
		}
		throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not allocate a merchant code.");
	}

	@Transactional
	public void reject(UUID applicationId, UUID adminId, String reason) {
		lockApplication(applicationId).reject(adminId, reason);
	}

	private MerchantApplication lockApplication(UUID id) {
		return applicationRepository.findForReviewById(id)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found."));
	}
}
