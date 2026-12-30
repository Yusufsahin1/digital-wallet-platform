package com.digitalwallet.payment.merchant.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.merchant.dto.ApplicationResponse;
import com.digitalwallet.payment.merchant.entity.MerchantApplication;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface MerchantApplicationRepository extends Repository<MerchantApplication, UUID> {

	MerchantApplication saveAndFlush(MerchantApplication application);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from MerchantApplication a where a.id = ?1")
	Optional<MerchantApplication> findForReview(UUID id);

	@Query("""
			select new com.digitalwallet.payment.merchant.dto.ApplicationResponse(
				a.id, a.businessName, a.businessDescription, a.status, a.createdAt, a.rejectionReason, null)
			from MerchantApplication a where a.status = PENDING
			order by a.createdAt, a.id
			""")
	Slice<ApplicationResponse> findPending(Pageable pageable);

	@Query("""
			select new com.digitalwallet.payment.merchant.dto.ApplicationResponse(
				a.id, a.businessName, a.businessDescription, a.status, a.createdAt,
				a.rejectionReason, m.merchantCode)
			from MerchantApplication a
			left join Merchant m on m.applicationId = a.id and a.status = APPROVED
			where a.userId = ?1
			order by a.createdAt desc, a.id desc
			limit 1
			""")
	Optional<ApplicationResponse> findLatestByUserId(UUID userId);
}
