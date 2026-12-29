package com.digitalwallet.payment.merchant.service;

import java.util.UUID;

import com.digitalwallet.payment.merchant.dto.ApplicationRequest;
import com.digitalwallet.payment.merchant.dto.ApplicationResponse;
import com.digitalwallet.payment.merchant.entity.MerchantApplication;
import com.digitalwallet.payment.merchant.repository.MerchantApplicationRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MerchantApplicationService {

	private final MerchantApplicationRepository applicationRepository;

	public MerchantApplicationService(MerchantApplicationRepository applicationRepository) {
		this.applicationRepository = applicationRepository;
	}

	@Transactional
	public ApplicationResponse submit(UUID userId, ApplicationRequest request) {
		try {
			applicationRepository.saveAndFlush(new MerchantApplication(
					userId, request.businessName(), request.businessDescription()));
		} catch (DataIntegrityViolationException exception) {
			if (exception.getCause() instanceof ConstraintViolationException violation
					&& "merchant_applications_active_unique".equals(violation.getConstraintName())) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "A pending or approved application exists.");
			}
			throw exception;
		}
		return current(userId);
	}

	@Transactional(readOnly = true)
	public ApplicationResponse current(UUID userId) {
		return applicationRepository.findLatestByUserId(userId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No merchant application found."));
	}
}
