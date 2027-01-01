package com.digitalwallet.wallet.exception;

import com.digitalwallet.wallet.controller.WalletPaymentController;
import com.digitalwallet.wallet.controller.WalletRefundController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {WalletPaymentController.class, WalletRefundController.class})
public class WalletPaymentExceptionHandler {

	@ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
			MethodArgumentTypeMismatchException.class, InvalidAmountException.class})
	public ProblemDetail invalidRequest() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid payment request.");
	}

	@ExceptionHandler(IdempotencyConflictException.class)
	public ProblemDetail conflictingPayment() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The request conflicts with an existing operation.");
	}
}
