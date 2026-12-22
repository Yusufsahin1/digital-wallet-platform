package com.digitalwallet.identity.auth.controller;

import java.time.Duration;
import java.time.Instant;

import com.digitalwallet.identity.auth.dto.LoginRequest;
import com.digitalwallet.identity.auth.dto.LoginResponse;
import com.digitalwallet.identity.auth.dto.SessionTokens;
import com.digitalwallet.identity.auth.service.LoginService;
import com.digitalwallet.identity.auth.service.RefreshTokenService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class LoginController {

	private static final String COOKIE = "refresh_token";
	private final LoginService loginService;
	private final RefreshTokenService refreshTokenService;
	private final boolean secureCookie;

	public LoginController(LoginService loginService, RefreshTokenService refreshTokenService,
			@Value("${identity.refresh.secure-cookie}") boolean secureCookie) {
		this.loginService = loginService;
		this.refreshTokenService = refreshTokenService;
		this.secureCookie = secureCookie;
	}

	@PostMapping("/login")
	public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
		return tokens(loginService.login(request));
	}

	@PostMapping("/refresh")
	public ResponseEntity<?> refresh(@CookieValue(name = COOKIE, required = false) String token,
			@RequestHeader(name = "X-Requested-With", defaultValue = "") String requestedWith) {
		if (!"XMLHttpRequest".equals(requestedWith)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		var result = refreshTokenService.refresh(token);
		if (result.isEmpty()) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore())
					.header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
					.body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invalid or expired session"));
		}
		return tokens(result.get());
	}

	@PostMapping("/logout")
	public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String token,
			@RequestHeader(name = "X-Requested-With", defaultValue = "") String requestedWith) {
		if (!"XMLHttpRequest".equals(requestedWith)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		refreshTokenService.logout(token);
		return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
	}

	private ResponseEntity<LoginResponse> tokens(SessionTokens tokens) {
		var remaining = Duration.between(Instant.now(), tokens.expiresAt());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.header(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), remaining))
				.body(tokens.response());
	}

	private String cookie(String value, Duration maxAge) {
		return ResponseCookie.from(COOKIE, value).path("/api/v1/auth").httpOnly(true)
				.sameSite("Strict").secure(secureCookie).maxAge(maxAge).build().toString();
	}
}
