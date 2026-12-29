package com.digitalwallet.payment.merchant.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.merchant.dto.ApplicationResponse;
import com.digitalwallet.payment.merchant.entity.MerchantApplication;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface MerchantApplicationRepository extends Repository<MerchantApplication, UUID> {

	MerchantApplication saveAndFlush(MerchantApplication application);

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
