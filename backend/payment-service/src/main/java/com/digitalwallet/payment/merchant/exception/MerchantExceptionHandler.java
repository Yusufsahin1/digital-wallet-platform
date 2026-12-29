package com.digitalwallet.payment.merchant.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class MerchantExceptionHandler {

	@ExceptionHandler(ResponseStatusException.class)
	public ProblemDetail applicationError(ResponseStatusException exception) {
		return exception.getBody();
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ProblemDetail invalidFields(MethodArgumentNotValidException exception) {
		var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request fields.");
		problem.setProperty("fields", exception.getFieldErrors().stream()
				.map(FieldError::getField).distinct().sorted().toList());
		return problem;
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ProblemDetail invalidBody() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"Provide a JSON object containing only businessName and businessDescription.");
	}
}
