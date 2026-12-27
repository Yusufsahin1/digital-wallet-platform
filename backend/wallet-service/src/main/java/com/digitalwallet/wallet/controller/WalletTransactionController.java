package com.digitalwallet.wallet.controller;

import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletTransactionRequest;
import com.digitalwallet.wallet.dto.WalletTransactionResult;
import com.digitalwallet.wallet.exception.InvalidIdempotencyKeyException;
import com.digitalwallet.wallet.service.WalletTransactionService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets/me")
public class WalletTransactionController {

	private final WalletTransactionService walletTransactionService;

	public WalletTransactionController(WalletTransactionService walletTransactionService) {
		this.walletTransactionService = walletTransactionService;
	}

	@PostMapping(path = "/deposits", consumes = MediaType.APPLICATION_JSON_VALUE)
	public WalletTransactionResult deposit(@AuthenticationPrincipal Jwt jwt,
			@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody WalletTransactionRequest request) {
		return walletTransactionService.deposit(UUID.fromString(jwt.getSubject()), parseKey(key), request.amount());
	}

	@PostMapping(path = "/withdrawals", consumes = MediaType.APPLICATION_JSON_VALUE)
	public WalletTransactionResult withdraw(@AuthenticationPrincipal Jwt jwt,
			@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody WalletTransactionRequest request) {
		return walletTransactionService.withdraw(UUID.fromString(jwt.getSubject()), parseKey(key), request.amount());
	}

	private UUID parseKey(String value) {
		if (!value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
			throw new InvalidIdempotencyKeyException();
		}
		return UUID.fromString(value);
	}
}
