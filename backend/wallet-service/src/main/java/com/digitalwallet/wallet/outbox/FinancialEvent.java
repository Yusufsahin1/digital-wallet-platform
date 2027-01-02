package com.digitalwallet.wallet.outbox;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

public record FinancialEvent(UUID eventId, String eventType, int eventVersion, Instant occurredAt,
		UUID transactionId, String amount, String currency, UUID sourceUserId, UUID destinationUserId,
		UUID paymentId, UUID refundId) {

	public static FinancialEvent deposit(UUID transactionId, UUID owner, BigDecimal amount) {
		return create("MoneyDeposited", transactionId, amount, null, owner, null, null);
	}

	public static FinancialEvent withdrawal(UUID transactionId, UUID owner, BigDecimal amount) {
		return create("MoneyWithdrawn", transactionId, amount, owner, null, null, null);
	}

	public static FinancialEvent transfer(UUID transactionId, UUID sender, UUID recipient, BigDecimal amount) {
		return create("TransferCompleted", transactionId, amount, sender, recipient, null, null);
	}

	public static FinancialEvent payment(UUID transactionId, UUID paymentId, UUID customer, UUID merchant,
			BigDecimal amount) {
		return create("PaymentPosted", transactionId, amount, customer, merchant, paymentId, null);
	}

	public static FinancialEvent refund(UUID transactionId, UUID paymentId, UUID refundId, UUID merchant,
			UUID customer, BigDecimal amount) {
		return create("RefundPosted", transactionId, amount, merchant, customer, paymentId, refundId);
	}

	private static FinancialEvent create(String type, UUID transactionId, BigDecimal amount, UUID source,
			UUID destination, UUID paymentId, UUID refundId) {
		return new FinancialEvent(UUID.randomUUID(), type, 1, Instant.now(), transactionId,
				amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString(), "TRY", source, destination,
				paymentId, refundId);
	}

	public UUID partitionKey() {
		return paymentId == null ? transactionId : paymentId;
	}
}
