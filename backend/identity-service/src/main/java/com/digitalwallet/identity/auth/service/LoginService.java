package com.digitalwallet.identity.auth.service;

import java.nio.charset.StandardCharsets;

import com.digitalwallet.identity.auth.dto.LoginRequest;
import com.digitalwallet.identity.auth.dto.SessionTokens;
import jakarta.validation.Valid;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class LoginService {

	private final AuthenticationManager authenticationManager;
	private final RefreshTokenService refreshTokenService;

	public LoginService(AuthenticationManager authenticationManager, RefreshTokenService refreshTokenService) {
		this.authenticationManager = authenticationManager;
		this.refreshTokenService = refreshTokenService;
	}

	public SessionTokens login(@Valid LoginRequest request) {
		return refreshTokenService.start(authenticate(request));
	}

	public Authentication authenticate(@Valid LoginRequest request) {
		// BCrypt only supports passwords up to 72 bytes.
		if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new BadCredentialsException("Invalid email or password");
		}
		var credentials = UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password());
		try {
			return authenticationManager.authenticate(credentials);
		} catch (BadCredentialsException | AccountStatusException exception) {
			throw new BadCredentialsException("Invalid email or password");
		}
	}
}
