package com.digitalwallet.wallet.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletTransactionHistory;
import com.digitalwallet.wallet.dto.WalletTransactionResult;
import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.entity.WalletReceipt;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.ledger.repository.LedgerTransactionRepository;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.repository.WalletReceiptRepository;
import com.digitalwallet.wallet.repository.WalletRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class WalletTransactionService {

	private final WalletRepository walletRepository;
	private final WalletReceiptRepository walletReceiptRepository;
	private final LedgerService ledgerService;
	private final LedgerTransactionRepository ledgerTransactionRepository;

	public WalletTransactionService(WalletRepository walletRepository, WalletReceiptRepository walletReceiptRepository,
			LedgerService ledgerService, LedgerTransactionRepository ledgerTransactionRepository) {
		this.walletRepository = walletRepository;
		this.walletReceiptRepository = walletReceiptRepository;
		this.ledgerService = ledgerService;
		this.ledgerTransactionRepository = ledgerTransactionRepository;
	}

	@Transactional(readOnly = true)
	public WalletTransactionHistory history(UUID userId, int page, int size) {
		Wallet wallet = walletRepository.findByUserId(userId).orElseThrow(WalletNotFoundException::new);
		var entries = ledgerTransactionRepository.findHistory(wallet.getId(), PageRequest.of(page, size));
		return new WalletTransactionHistory(entries.getContent(), page, size, entries.hasNext());
	}

	public WalletTransactionResult deposit(UUID userId, UUID idempotencyKey, BigDecimal amount) {
		return execute(userId, idempotencyKey, amount, TransactionType.DEPOSIT);
	}

	public WalletTransactionResult withdraw(UUID userId, UUID idempotencyKey, BigDecimal amount) {
		return execute(userId, idempotencyKey, amount, TransactionType.WITHDRAWAL);
	}

	private WalletTransactionResult execute(UUID userId, UUID key, BigDecimal amount, TransactionType type) {
		if (key == null) {
			throw new IllegalArgumentException("Idempotency key is required");
		}
		// Lock first so concurrent retries see the receipt committed by the preceding request.
		Wallet wallet = walletRepository.findByUserIdForUpdate(userId).orElseThrow(WalletNotFoundException::new);
		var receipt = walletReceiptRepository.findByWalletIdAndIdempotencyKey(wallet.getId(), key);
		if (receipt.isPresent()) {
			return replay(receipt.get(), type, amount);
		}

		UUID transactionId;
		switch (type) {
			case DEPOSIT -> {
				wallet.deposit(amount);
				transactionId = ledgerService.recordDeposit(wallet.getId(), amount);
			}
			case WITHDRAWAL -> {
				wallet.withdraw(amount);
				transactionId = ledgerService.recordWithdrawal(wallet.getId(), amount);
			}
			default -> throw new IllegalArgumentException("Unsupported wallet operation");
		}

		walletReceiptRepository.save(new WalletReceipt(wallet, key, transactionId));
		return new WalletTransactionResult(transactionId, type, amount.setScale(2, RoundingMode.UNNECESSARY),
				wallet.getBalance(), wallet.getCurrency());
	}

	private WalletTransactionResult replay(WalletReceipt receipt, TransactionType type, BigDecimal amount) {
		LedgerTransaction original = ledgerTransactionRepository.findById(receipt.getTransactionId())
				.orElseThrow(() -> new IllegalStateException("Missing ledger transaction for wallet receipt"));
		if (original.getTransactionType() != type || amount == null || original.getAmount().compareTo(amount) != 0) {
			throw new IdempotencyConflictException();
		}
		return new WalletTransactionResult(original.getId(), type, original.getAmount(), receipt.getBalanceAfter(),
				original.getCurrency());
	}
}
