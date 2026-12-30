package com.digitalwallet.payment.payment.entity;

import java.math.BigDecimal;
import java.util.UUID;

import com.digitalwallet.payment.payment.enums.PaymentStatus;
import com.digitalwallet.payment.payment.exception.InvalidPaymentStateException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

	private final UUID transaction = UUID.randomUUID();

	private Payment create(BigDecimal amount) {
		return Payment.create(UUID.randomUUID(), UUID.randomUUID(), amount, UUID.randomUUID());
	}

	@ParameterizedTest
	@ValueSource(strings = {"0.01", "1", "250.500", "50000.00"})
	void createsPendingTryPayment(BigDecimal amount) {
		var payment = create(amount);
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(payment.getAmount()).isEqualByComparingTo(amount);
		assertThat(payment.getAmount().scale()).isEqualTo(2);
		assertThat(payment.getCurrency()).isEqualTo("TRY");
		assertThat(payment.getWalletTransactionId()).isNull();
		assertThat(payment.getFailureReason()).isNull();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"-1", "0", "0.009", "1.001", "49999.999", "50000.01"})
	void rejectsOutOfRangeOrFractionalKurus(BigDecimal amount) {
		assertThatThrownBy(() -> create(amount)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void invalidResultsLeaveThePaymentPending() {
		var payment = create(BigDecimal.ONE);
		assertThatThrownBy(() -> payment.complete(null)).isInstanceOf(NullPointerException.class);
		for (String reason : new String[]{null, "  ", "x".repeat(101)}) {
			assertThatThrownBy(() -> payment.fail(reason)).isInstanceOf(IllegalArgumentException.class);
		}
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
		assertThat(payment.getFailureReason()).isNull();
		assertThat(payment.getWalletTransactionId()).isNull();
	}

	@Test
	void failedRefundAllowsAnotherAttemptAndPreservesOriginalPosting() {
		var payment = create(BigDecimal.ONE);
		payment.complete(transaction);
		payment.startRefund();
		payment.failRefund();
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
		payment.startRefund();
		payment.completeRefund();
		assertThat(payment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
		assertThat(payment.getWalletTransactionId()).isEqualTo(transaction);
		assertThat(payment.getFailureReason()).isNull();
	}

	@ParameterizedTest
	@EnumSource(PaymentStatus.class)
	void rejectsEveryInvalidTransition(PaymentStatus state) {
		var payment = create(BigDecimal.ONE);
		switch (state) {
			case PENDING -> { }
			case FAILED -> payment.fail("INSUFFICIENT_FUNDS");
			case COMPLETED -> payment.complete(transaction);
			case REFUND_PENDING, REFUNDED -> {
				payment.complete(transaction);
				payment.startRefund();
				if (state == PaymentStatus.REFUNDED) payment.completeRefund();
			}
		}
		if (state != PaymentStatus.PENDING) {
			assertThatThrownBy(() -> payment.complete(UUID.randomUUID())).isInstanceOf(InvalidPaymentStateException.class);
			assertThatThrownBy(() -> payment.fail("DECLINED")).isInstanceOf(InvalidPaymentStateException.class);
		}
		if (state != PaymentStatus.COMPLETED) {
			assertThatThrownBy(payment::startRefund).isInstanceOf(InvalidPaymentStateException.class);
		}
		if (state != PaymentStatus.REFUND_PENDING) {
			assertThatThrownBy(payment::completeRefund).isInstanceOf(InvalidPaymentStateException.class);
			assertThatThrownBy(payment::failRefund).isInstanceOf(InvalidPaymentStateException.class);
		}
		assertThat(payment.getStatus()).isEqualTo(state);
	}
}
