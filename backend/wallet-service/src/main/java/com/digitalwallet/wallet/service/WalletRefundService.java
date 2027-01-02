package com.digitalwallet.wallet.service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.RefundOperation;
import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.PaymentFailure;
import com.digitalwallet.wallet.exception.BalanceLimitExceededException;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InactiveWalletException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.outbox.FinancialEvent;
import com.digitalwallet.wallet.outbox.repository.OutboxEventRepository;
import com.digitalwallet.wallet.repository.PaymentOperationRepository;
import com.digitalwallet.wallet.repository.RefundOperationRepository;
import com.digitalwallet.wallet.repository.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletRefundService {

	private final RefundOperationRepository refundOperationRepository;
	private final PaymentOperationRepository paymentOperationRepository;
	private final WalletRepository walletRepository;
	private final LedgerService ledgerService;
	private final OutboxEventRepository outboxEventRepository;

	public WalletRefundService(RefundOperationRepository refundOperationRepository,
			PaymentOperationRepository paymentOperationRepository, WalletRepository walletRepository,
			LedgerService ledgerService, OutboxEventRepository outboxEventRepository) {
		this.refundOperationRepository = refundOperationRepository;
		this.paymentOperationRepository = paymentOperationRepository;
		this.walletRepository = walletRepository;
		this.ledgerService = ledgerService;
		this.outboxEventRepository = outboxEventRepository;
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public RefundOperation process(UUID refundId, UUID paymentId) {
		Objects.requireNonNull(refundId);
		Objects.requireNonNull(paymentId);

		refundOperationRepository.lockRefund(refundId);
		var prior = refundOperationRepository.findById(refundId);
		if (prior.isPresent()) {
			RefundOperation operation = prior.get();
			if (!operation.getPaymentId().equals(paymentId)) {
				throw new IdempotencyConflictException();
			}
			return operation;
		}

		paymentOperationRepository.lockPayment(paymentId);
		var original = paymentOperationRepository.findById(paymentId)
				.filter(operation -> operation.getTransactionId() != null)
				.orElseThrow(() -> new IllegalStateException("Successful Wallet payment not found."));
		if (refundOperationRepository.existsByPaymentIdAndTransactionIdIsNotNull(paymentId)) {
			throw new IdempotencyConflictException();
		}

		var wallets = walletRepository.findPaymentWalletsForUpdate(original.getCustomerId(), original.getMerchantUserId());
		Wallet customer = wallets.stream().filter(wallet -> wallet.getUserId().equals(original.getCustomerId()))
				.findFirst().orElseThrow();
		Wallet merchant = wallets.stream().filter(wallet -> wallet.getUserId().equals(original.getMerchantUserId()))
				.findFirst().orElseThrow();

		PaymentFailure failure = null;
		try {
			merchant.refundCustomer(customer, original.getAmount());
		} catch (InactiveWalletException exception) {
			failure = PaymentFailure.INACTIVE_WALLET;
		} catch (InsufficientBalanceException exception) {
			failure = PaymentFailure.INSUFFICIENT_FUNDS;
		} catch (BalanceLimitExceededException exception) {
			failure = PaymentFailure.BALANCE_LIMIT_EXCEEDED;
		}

		UUID transactionId = null;
		if (failure == null) {
			transactionId = ledgerService.recordRefund(merchant.getId(), customer.getId(), original.getAmount());
			outboxEventRepository.append(FinancialEvent.refund(transactionId, paymentId, refundId,
					merchant.getUserId(), customer.getUserId(), original.getAmount()));
		}
		return refundOperationRepository.save(new RefundOperation(refundId, paymentId, transactionId, failure));
	}

	@Transactional(readOnly = true)
	public Optional<RefundOperation> findResult(UUID refundId) {
		return refundOperationRepository.findById(refundId);
	}
}
