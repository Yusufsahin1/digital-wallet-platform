package com.digitalwallet.wallet.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import org.springframework.data.repository.Repository;

public interface WalletRepository extends Repository<Wallet, UUID> {

	Wallet saveAndFlush(Wallet wallet);

	Optional<Wallet> findByUserId(UUID userId);

	Optional<Wallet> findByWalletNumber(String walletNumber);
}
