package com.digitalwallet.wallet.service;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.wallet.entity.PaymentOperation;
import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.PaymentFailure;
import com.digitalwallet.wallet.exception.BalanceLimitExceededException;
import com.digitalwallet.wallet.exception.IdempotencyConflictException;
import com.digitalwallet.wallet.exception.InactiveWalletException;
import com.digitalwallet.wallet.exception.InsufficientBalanceException;
import com.digitalwallet.wallet.exception.InvalidTransferException;
import com.digitalwallet.wallet.ledger.service.LedgerService;
import com.digitalwallet.wallet.outbox.FinancialEvent;
import com.digitalwallet.wallet.outbox.repository.OutboxEventRepository;
import com.digitalwallet.wallet.repository.PaymentOperationRepository;
import com.digitalwallet.wallet.repository.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletPaymentService {

	private final PaymentOperationRepository paymentOperationRepository;
	private final WalletRepository walletRepository;
	private final LedgerService ledgerService;
	private final OutboxEventRepository outboxEventRepository;

	public WalletPaymentService(PaymentOperationRepository paymentOperationRepository,
			WalletRepository walletRepository, LedgerService ledgerService,
			OutboxEventRepository outboxEventRepository) {
		this.paymentOperationRepository = paymentOperationRepository;
		this.walletRepository = walletRepository;
		this.ledgerService = ledgerService;
		this.outboxEventRepository = outboxEventRepository;
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public PaymentOperation process(UUID paymentId, UUID customerId, UUID merchantUserId, BigDecimal amount,
			String currency) {
		Objects.requireNonNull(paymentId);
		Objects.requireNonNull(customerId);
		Objects.requireNonNull(merchantUserId);
		if (!"TRY".equals(currency)) {
			throw new IllegalArgumentException("Payment currency must be TRY");
		}
		BigDecimal value = Wallet.paymentAmount(amount);

		paymentOperationRepository.lockPayment(paymentId);
		var previous = paymentOperationRepository.findById(paymentId);
		if (previous.isPresent()) {
			var operation = previous.get();
			if (!operation.matches(customerId, merchantUserId, value)) {
				throw new IdempotencyConflictException();
			}
			return operation;
		}

		var locked = walletRepository.findPaymentWalletsForUpdate(customerId, merchantUserId);
		Wallet customer = locked.stream().filter(wallet -> wallet.getUserId().equals(customerId)).findFirst().orElse(null);
		Wallet merchant = locked.stream().filter(wallet -> wallet.getUserId().equals(merchantUserId)).findFirst().orElse(null);
		PaymentFailure failure = moveFunds(customer, merchant, value);
		UUID transactionId = null;
		if (failure == null) {
			transactionId = ledgerService.recordPayment(customer.getId(), merchant.getId(), value);
			outboxEventRepository.append(FinancialEvent.payment(transactionId, paymentId,
					customerId, merchantUserId, value));
		}
		return paymentOperationRepository.save(new PaymentOperation(
				paymentId, customerId, merchantUserId, value, transactionId, failure));
	}

	@Transactional(readOnly = true)
	public Optional<PaymentOperation> findResult(UUID paymentId) {
		return paymentOperationRepository.findById(paymentId);
	}

	private PaymentFailure moveFunds(Wallet customer, Wallet merchant, BigDecimal value) {
		if (customer == null || merchant == null) {
			return PaymentFailure.WALLET_NOT_FOUND;
		}
		try {
			customer.payMerchant(merchant, value);
			return null;
		} catch (InvalidTransferException exception) {
			return PaymentFailure.INVALID_WALLET_TYPE;
		} catch (InactiveWalletException exception) {
			return PaymentFailure.INACTIVE_WALLET;
		} catch (InsufficientBalanceException exception) {
			return PaymentFailure.INSUFFICIENT_FUNDS;
		} catch (BalanceLimitExceededException exception) {
			return PaymentFailure.BALANCE_LIMIT_EXCEEDED;
		}
	}
}
