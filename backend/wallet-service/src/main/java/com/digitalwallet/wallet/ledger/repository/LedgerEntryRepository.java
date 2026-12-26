package com.digitalwallet.wallet.ledger.repository;

import java.util.List;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.entity.LedgerEntry;
import org.springframework.data.repository.Repository;

public interface LedgerEntryRepository extends Repository<LedgerEntry, UUID> {

	LedgerEntry save(LedgerEntry entry);

	List<LedgerEntry> findByTransactionId(UUID transactionId);
}
