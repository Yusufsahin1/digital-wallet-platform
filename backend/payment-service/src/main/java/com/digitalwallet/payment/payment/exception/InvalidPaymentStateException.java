package com.digitalwallet.payment.payment.exception;

import com.digitalwallet.payment.payment.enums.PaymentStatus;

public class InvalidPaymentStateException extends IllegalStateException {

	public InvalidPaymentStateException(PaymentStatus expected, PaymentStatus actual) {
		super("Expected payment status " + expected + " but found " + actual);
	}
}
