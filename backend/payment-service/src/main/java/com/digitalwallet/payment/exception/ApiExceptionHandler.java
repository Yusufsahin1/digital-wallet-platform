package com.digitalwallet.payment.exception;

import com.digitalwallet.payment.merchant.exception.ApplicationAlreadyReviewedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(ApplicationAlreadyReviewedException.class)
	public ProblemDetail alreadyReviewed() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Application has already been reviewed.");
	}

	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	public ProblemDetail invalidParameter() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request parameter.");
	}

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
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid JSON request body.");
	}
}
