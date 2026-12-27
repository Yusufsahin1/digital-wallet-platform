package com.digitalwallet.wallet.ledger.repository;

import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletTransactionItem;
import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface LedgerTransactionRepository extends Repository<LedgerTransaction, UUID> {

	LedgerTransaction save(LedgerTransaction transaction);

	Optional<LedgerTransaction> findById(UUID id);

	@Query("""
			select a.walletId from LedgerEntry e
			join LedgerAccount a on a.id = e.accountId
			where e.transactionId = ?1 and e.amount > 0
			""")
	Optional<UUID> findCreditedWalletId(UUID transactionId);

	@Query("""
			select new com.digitalwallet.wallet.dto.WalletTransactionItem(
				t.id, t.transactionType, e.amount, t.currency, e.createdAt)
			from LedgerEntry e
			join LedgerAccount a on a.id = e.accountId
			join LedgerTransaction t on t.id = e.transactionId
			where a.walletId = ?1
			order by e.createdAt desc, e.id desc
			""")
	Slice<WalletTransactionItem> findHistory(UUID walletId, Pageable pageable);
}
