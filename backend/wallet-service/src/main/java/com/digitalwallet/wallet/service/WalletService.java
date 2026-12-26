package com.digitalwallet.wallet.service;

import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletResponse;
import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.exception.WalletAlreadyExistsException;
import com.digitalwallet.wallet.exception.WalletNotFoundException;
import com.digitalwallet.wallet.exception.WalletNumberGenerationException;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.repository.WalletRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class WalletService {

	private static final int MAX_ATTEMPTS = 3;

	private final WalletRepository walletRepository;
	private final LedgerService ledgerService;
	private final TransactionTemplate creationTransaction;

	public WalletService(WalletRepository walletRepository, LedgerService ledgerService,
			PlatformTransactionManager transactionManager) {
		this.walletRepository = walletRepository;
		this.ledgerService = ledgerService;
		creationTransaction = new TransactionTemplate(transactionManager);
		creationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public WalletResponse openWallet(UUID userId, WalletType type) {
		for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
			try {
				return creationTransaction.execute(status -> {
					Wallet wallet = walletRepository.saveAndFlush(Wallet.create(userId, type));
					ledgerService.createWalletAccount(wallet.getId());
					return WalletResponse.from(wallet);
				});
			} catch (DataIntegrityViolationException exception) {
				// PostgreSQL requires a rollback before another insert can succeed.
				if (!(exception.getCause() instanceof ConstraintViolationException violation)) {
					throw exception;
				}
				if ("wallets_user_id_unique".equals(violation.getConstraintName())) {
					throw new WalletAlreadyExistsException();
				}
				if (!"wallets_number_unique".equals(violation.getConstraintName())) {
					throw exception;
				}
			}
		}
		throw new WalletNumberGenerationException();
	}

	public WalletResponse current(UUID userId) {
		return walletRepository.findByUserId(userId)
				.map(WalletResponse::from)
				.orElseThrow(WalletNotFoundException::new);
	}
}
