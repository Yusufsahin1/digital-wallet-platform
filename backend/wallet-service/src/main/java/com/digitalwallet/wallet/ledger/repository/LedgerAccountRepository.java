package com.digitalwallet.wallet.ledger.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.entity.LedgerAccount;
import com.digitalwallet.wallet.ledger.enums.LedgerAccountType;
import org.springframework.data.repository.Repository;

public interface LedgerAccountRepository extends Repository<LedgerAccount, UUID> {

	LedgerAccount save(LedgerAccount account);

	Optional<LedgerAccount> findByWalletId(UUID walletId);

	Optional<LedgerAccount> findByAccountTypeAndCurrency(LedgerAccountType accountType, String currency);
}
