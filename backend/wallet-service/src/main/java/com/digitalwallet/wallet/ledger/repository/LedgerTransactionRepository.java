package com.digitalwallet.wallet.ledger.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import org.springframework.data.repository.Repository;

public interface LedgerTransactionRepository extends Repository<LedgerTransaction, UUID> {

	LedgerTransaction save(LedgerTransaction transaction);

	Optional<LedgerTransaction> findById(UUID id);
}
