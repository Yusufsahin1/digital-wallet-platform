package com.digitalwallet.wallet.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface WalletRepository extends Repository<Wallet, UUID> {

	Wallet saveAndFlush(Wallet wallet);

	Optional<Wallet> findByUserId(UUID userId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select w from Wallet w where w.userId = ?1")
	Optional<Wallet> findByUserIdForUpdate(UUID userId);

	Optional<Wallet> findByWalletNumber(String walletNumber);
}
