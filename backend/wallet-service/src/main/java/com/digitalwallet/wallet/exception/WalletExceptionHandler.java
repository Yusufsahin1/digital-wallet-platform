package com.digitalwallet.wallet.exception;

import com.digitalwallet.wallet.controller.WalletController;
import com.digitalwallet.wallet.controller.WalletTransactionController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = {WalletController.class, WalletTransactionController.class})
public class WalletExceptionHandler {

	@ExceptionHandler({HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
	public ProblemDetail invalidPagination() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"Use an integer page from 0 to 1000000 and size from 1 to 100.");
	}

	@ExceptionHandler({MissingRequestHeaderException.class, InvalidIdempotencyKeyException.class})
	public ProblemDetail invalidKey() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Provide one UUID in the Idempotency-Key header.");
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ProblemDetail invalidBody() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Provide a JSON object with only a numeric amount.");
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, InvalidAmountException.class})
	public ProblemDetail invalidAmount() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"Enter a TRY amount from 1.00 to 50000.00 in whole kuruş.");
	}

	@ExceptionHandler(IdempotencyConflictException.class)
	public ProblemDetail idempotencyConflict() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
				"This idempotency key was already used for a different operation or amount.");
	}

	@ExceptionHandler(InactiveWalletException.class)
	public ProblemDetail inactiveWallet() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The wallet is not active.");
	}

	@ExceptionHandler(InsufficientBalanceException.class)
	public ProblemDetail insufficientBalance() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Insufficient wallet balance.");
	}

	@ExceptionHandler(BalanceLimitExceededException.class)
	public ProblemDetail balanceLimitExceeded() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The deposit would exceed the wallet balance limit.");
	}

	@ExceptionHandler(WalletAlreadyExistsException.class)
	public ProblemDetail alreadyExists() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "This account already has a wallet.");
	}

	@ExceptionHandler(WalletNotFoundException.class)
	public ProblemDetail notFound() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "No wallet found for this account.");
	}

	@ExceptionHandler(WalletNumberGenerationException.class)
	public ProblemDetail numberUnavailable() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"Could not allocate a wallet number. Please try again.");
	}
}
