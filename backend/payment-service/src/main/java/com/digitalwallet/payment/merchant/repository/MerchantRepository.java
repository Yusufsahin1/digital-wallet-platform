package com.digitalwallet.payment.merchant.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.payment.merchant.entity.Merchant;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface MerchantRepository extends Repository<Merchant, UUID> {

	Merchant saveAndFlush(Merchant merchant);

	@Query("select m.userId from Merchant m where m.id = ?1")
	Optional<UUID> findUserIdById(UUID merchantId);

	@Query("select m.id from Merchant m where m.merchantCode = ?1")
	Optional<UUID> findIdByCode(String merchantCode);
}
