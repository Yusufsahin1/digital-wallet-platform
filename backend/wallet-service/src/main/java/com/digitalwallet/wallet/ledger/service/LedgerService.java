package com.digitalwallet.wallet.ledger.service;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import com.digitalwallet.wallet.ledger.entity.LedgerAccount;
import com.digitalwallet.wallet.ledger.entity.LedgerEntry;
import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import com.digitalwallet.wallet.ledger.enums.LedgerAccountType;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.ledger.repository.LedgerAccountRepository;
import com.digitalwallet.wallet.ledger.repository.LedgerEntryRepository;
import com.digitalwallet.wallet.ledger.repository.LedgerTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class LedgerService {

	private final LedgerAccountRepository ledgerAccountRepository;
	private final LedgerTransactionRepository ledgerTransactionRepository;
	private final LedgerEntryRepository ledgerEntryRepository;

	public LedgerService(LedgerAccountRepository ledgerAccountRepository,
			LedgerTransactionRepository ledgerTransactionRepository, LedgerEntryRepository ledgerEntryRepository) {
		this.ledgerAccountRepository = ledgerAccountRepository;
		this.ledgerTransactionRepository = ledgerTransactionRepository;
		this.ledgerEntryRepository = ledgerEntryRepository;
	}

	public void createWalletAccount(UUID walletId) {
		ledgerAccountRepository.save(LedgerAccount.forWallet(walletId));
	}

	public UUID recordDeposit(UUID walletId, BigDecimal amount) {
		return post(TransactionType.DEPOSIT, systemAccountId(), walletAccountId(walletId), amount);
	}

	public UUID recordWithdrawal(UUID walletId, BigDecimal amount) {
		return post(TransactionType.WITHDRAWAL, walletAccountId(walletId), systemAccountId(), amount);
	}

	public UUID recordTransfer(UUID sourceWalletId, UUID destinationWalletId, BigDecimal amount) {
		return post(TransactionType.TRANSFER, walletAccountId(sourceWalletId), walletAccountId(destinationWalletId), amount);
	}

	public UUID recordPayment(UUID sourceWalletId, UUID destinationWalletId, BigDecimal amount) {
		return post(TransactionType.PAYMENT, walletAccountId(sourceWalletId), walletAccountId(destinationWalletId), amount);
	}

	public UUID recordRefund(UUID merchantWalletId, UUID customerWalletId, BigDecimal amount) {
		return post(TransactionType.REFUND, walletAccountId(merchantWalletId), walletAccountId(customerWalletId), amount);
	}

	private UUID post(TransactionType type, UUID sourceId, UUID destinationId, BigDecimal amount) {
		if (sourceId.equals(destinationId)) {
			throw new IllegalArgumentException("Ledger accounts must be distinct");
		}
		LedgerTransaction transaction = ledgerTransactionRepository.save(LedgerTransaction.create(type, amount));
		ledgerEntryRepository.save(LedgerEntry.create(transaction.getId(), sourceId, transaction.getAmount().negate()));
		ledgerEntryRepository.save(LedgerEntry.create(transaction.getId(), destinationId, transaction.getAmount()));
		return transaction.getId();
	}

	private UUID walletAccountId(UUID walletId) {
		return ledgerAccountRepository.findByWalletId(Objects.requireNonNull(walletId))
				.orElseThrow(() -> new IllegalStateException("Missing wallet ledger account")).getId();
	}

	private UUID systemAccountId() {
		return ledgerAccountRepository.findByAccountTypeAndCurrency(LedgerAccountType.SYSTEM, "TRY")
				.orElseThrow(() -> new IllegalStateException("Missing TRY system account")).getId();
	}
}
