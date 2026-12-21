package com.digitalwallet.identity.auth.exception;

public class EmailAlreadyRegisteredException extends RuntimeException {

	public EmailAlreadyRegisteredException() {
		super("Email is already registered");
	}
}
