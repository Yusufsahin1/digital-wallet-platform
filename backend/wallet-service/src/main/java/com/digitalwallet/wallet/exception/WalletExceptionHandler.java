package com.digitalwallet.wallet.exception;

import com.digitalwallet.wallet.controller.WalletController;
import com.digitalwallet.wallet.controller.WalletTransactionController;
import com.digitalwallet.wallet.dto.WalletTransferRequest;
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
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Check the JSON fields and their data types.");
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ProblemDetail invalidRequest(MethodArgumentNotValidException exception) {
		if (exception.getBindingResult().getTarget() instanceof WalletTransferRequest) {
			return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
					"Provide a 12-digit recipientWalletNumber and a TRY amount from 0.01 to 25000.00 in whole kuruş.");
		}
		return invalidAmount();
	}

	@ExceptionHandler(InvalidTransferException.class)
	public ProblemDetail invalidTransfer() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "These wallets cannot complete this transfer.");
	}

	@ExceptionHandler(InvalidAmountException.class)
	public ProblemDetail invalidAmount() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"Enter a TRY amount from 1.00 to 50000.00 in whole kuruş.");
	}

	@ExceptionHandler(IdempotencyConflictException.class)
	public ProblemDetail idempotencyConflict() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
				"This idempotency key was already used for a different operation, amount or recipient.");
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
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The operation would exceed the wallet balance limit.");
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
