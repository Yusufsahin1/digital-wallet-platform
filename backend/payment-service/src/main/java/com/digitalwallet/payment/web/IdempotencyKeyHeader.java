package com.digitalwallet.payment.web;

import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class IdempotencyKeyHeader {

	private static final Pattern UUID_FORMAT =
			Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);

	private IdempotencyKeyHeader() {
	}

	public static UUID parse(HttpServletRequest request) {
		var values = request.getHeaders("Idempotency-Key");
		if (values.hasMoreElements()) {
			String value = values.nextElement();
			if (!values.hasMoreElements() && UUID_FORMAT.matcher(value).matches()) {
				return UUID.fromString(value);
			}
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide one UUID in the Idempotency-Key header.");
	}
}
