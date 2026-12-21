package com.digitalwallet.identity.auth.exception;

import com.digitalwallet.identity.auth.controller.LoginController;
import com.digitalwallet.identity.auth.controller.RegistrationController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {RegistrationController.class, LoginController.class})
public class AuthExceptionHandler {

	@ExceptionHandler(BadCredentialsException.class)
	public ProblemDetail invalidCredentials() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invalid email or password");
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ProblemDetail invalidFields(MethodArgumentNotValidException exception) {
		var problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request fields.");
		problem.setProperty("fields", exception.getFieldErrors().stream()
				.map(FieldError::getField).distinct().sorted().toList());
		return problem;
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ProblemDetail unreadableBody() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
				"Provide a JSON object containing only email and password.");
	}

	@ExceptionHandler(EmailAlreadyRegisteredException.class)
	public ProblemDetail emailAlreadyRegistered() {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Email is already registered.");
	}
}
