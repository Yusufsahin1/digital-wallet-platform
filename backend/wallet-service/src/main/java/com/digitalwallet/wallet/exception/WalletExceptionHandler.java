package com.digitalwallet.wallet.exception;

import com.digitalwallet.wallet.controller.WalletController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = WalletController.class)
public class WalletExceptionHandler {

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
