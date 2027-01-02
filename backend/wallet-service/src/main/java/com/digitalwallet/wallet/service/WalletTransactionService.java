package com.digitalwallet.wallet.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletTransactionHistoryResponse;
import com.digitalwallet.wallet.dto.WalletTransactionResponse;
import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.entity.WalletReceipt;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InvalidTransferException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.ledger.entity.LedgerTransaction;
import com.digitalwallet.wallet.ledger.enums.TransactionType;
import com.digitalwallet.wallet.ledger.repository.LedgerTransactionRepository;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.outbox.FinancialEvent;
import com.digitalwallet.wallet.outbox.repository.OutboxEventRepository;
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
	private final OutboxEventRepository outboxEventRepository;

	public WalletTransactionService(WalletRepository walletRepository, WalletReceiptRepository walletReceiptRepository,
			LedgerService ledgerService, LedgerTransactionRepository ledgerTransactionRepository,
			OutboxEventRepository outboxEventRepository) {
		this.walletRepository = walletRepository;
		this.walletReceiptRepository = walletReceiptRepository;
		this.ledgerService = ledgerService;
		this.ledgerTransactionRepository = ledgerTransactionRepository;
		this.outboxEventRepository = outboxEventRepository;
	}

	@Transactional(readOnly = true)
	public WalletTransactionHistoryResponse history(UUID userId, int page, int size) {
		Wallet wallet = walletRepository.findByUserId(userId).orElseThrow(WalletNotFoundException::new);
		var entries = ledgerTransactionRepository.findHistory(wallet.getId(), PageRequest.of(page, size));
		return new WalletTransactionHistoryResponse(entries.getContent(), page, size, entries.hasNext());
	}

	public WalletTransactionResponse deposit(UUID userId, UUID idempotencyKey, BigDecimal amount) {
		return execute(userId, idempotencyKey, amount, TransactionType.DEPOSIT);
	}

	public WalletTransactionResponse withdraw(UUID userId, UUID idempotencyKey, BigDecimal amount) {
		return execute(userId, idempotencyKey, amount, TransactionType.WITHDRAWAL);
	}

	public WalletTransactionResponse transfer(UUID userId, UUID key, String recipientWalletNumber, BigDecimal amount) {
		if (key == null) {
			throw new IllegalArgumentException("Idempotency key is required");
		}
		var wallets = walletRepository.findTransferWalletsForUpdate(userId, recipientWalletNumber);
		Wallet sender = wallets.stream().filter(w -> w.getUserId().equals(userId))
				.findFirst().orElseThrow(WalletNotFoundException::new);
		var recipient = wallets.stream().filter(w -> w.getWalletNumber().equals(recipientWalletNumber)).findFirst();
		var receipt = walletReceiptRepository.findByWalletIdAndIdempotencyKey(sender.getId(), key);
		if (receipt.isPresent()) {
			var result = replay(receipt.get(), TransactionType.TRANSFER, amount);
			UUID originalRecipient = ledgerTransactionRepository.findCreditedWalletId(result.transactionId())
					.orElseThrow(() -> new IllegalStateException("Missing transfer recipient"));
			if (recipient.isEmpty() || !originalRecipient.equals(recipient.get().getId())) {
				throw new IdempotencyConflictException();
			}
			return result;
		}

		Wallet destination = recipient.orElseThrow(InvalidTransferException::new);
		sender.transferTo(destination, amount);
		UUID transactionId = ledgerService.recordTransfer(sender.getId(), destination.getId(), amount);
		outboxEventRepository.append(FinancialEvent.transfer(transactionId, userId, destination.getUserId(), amount));
		return saveReceipt(sender, key, transactionId, TransactionType.TRANSFER, amount);
	}

	private WalletTransactionResponse execute(UUID userId, UUID key, BigDecimal amount, TransactionType type) {
		if (key == null) {
			throw new IllegalArgumentException("Idempotency key is required");
		}
		// Lock first so concurrent retries see the receipt committed by the preceding request.
		Wallet wallet = walletRepository.findForUpdateByUserId(userId).orElseThrow(WalletNotFoundException::new);
		var receipt = walletReceiptRepository.findByWalletIdAndIdempotencyKey(wallet.getId(), key);
		if (receipt.isPresent()) {
			return replay(receipt.get(), type, amount);
		}

		UUID transactionId;
		switch (type) {
			case DEPOSIT -> {
				wallet.deposit(amount);
				transactionId = ledgerService.recordDeposit(wallet.getId(), amount);
				outboxEventRepository.append(FinancialEvent.deposit(transactionId, userId, amount));
			}
			case WITHDRAWAL -> {
				wallet.withdraw(amount);
				transactionId = ledgerService.recordWithdrawal(wallet.getId(), amount);
				outboxEventRepository.append(FinancialEvent.withdrawal(transactionId, userId, amount));
			}
			default -> throw new IllegalArgumentException("Unsupported wallet operation");
		}

		return saveReceipt(wallet, key, transactionId, type, amount);
	}

	private WalletTransactionResponse saveReceipt(Wallet wallet, UUID key, UUID transactionId,
			TransactionType type, BigDecimal amount) {
		walletReceiptRepository.save(new WalletReceipt(wallet, key, transactionId));
		return new WalletTransactionResponse(transactionId, type, amount.setScale(2, RoundingMode.UNNECESSARY),
				wallet.getBalance(), wallet.getCurrency());
	}

	private WalletTransactionResponse replay(WalletReceipt receipt, TransactionType type, BigDecimal amount) {
		LedgerTransaction original = ledgerTransactionRepository.findById(receipt.getTransactionId())
				.orElseThrow(() -> new IllegalStateException("Missing ledger transaction for wallet receipt"));
		if (original.getTransactionType() != type || amount == null || original.getAmount().compareTo(amount) != 0) {
			throw new IdempotencyConflictException();
		}
		return new WalletTransactionResponse(original.getId(), type, original.getAmount(), receipt.getBalanceAfter(),
				original.getCurrency());
	}
}
