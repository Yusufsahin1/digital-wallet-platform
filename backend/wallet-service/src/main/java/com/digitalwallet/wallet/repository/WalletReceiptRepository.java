package com.digitalwallet.wallet.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.WalletReceipt;
import org.springframework.data.repository.Repository;

public interface WalletReceiptRepository extends Repository<WalletReceipt, UUID> {

	WalletReceipt save(WalletReceipt receipt);

	Optional<WalletReceipt> findByWalletIdAndIdempotencyKey(UUID walletId, UUID idempotencyKey);
}
