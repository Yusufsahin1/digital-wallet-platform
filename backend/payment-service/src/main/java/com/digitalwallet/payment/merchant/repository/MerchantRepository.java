package com.digitalwallet.payment.merchant.repository;

import java.util.UUID;

import com.digitalwallet.payment.merchant.entity.Merchant;
import org.springframework.data.repository.Repository;

public interface MerchantRepository extends Repository<Merchant, UUID> {

	Merchant saveAndFlush(Merchant merchant);
}
