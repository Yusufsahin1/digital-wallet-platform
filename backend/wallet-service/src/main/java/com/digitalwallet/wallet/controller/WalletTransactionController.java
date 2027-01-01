package com.digitalwallet.wallet.controller;

import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletTransactionHistoryResponse;
import com.digitalwallet.wallet.dto.WalletTransactionRequest;
import com.digitalwallet.wallet.dto.WalletTransactionResponse;
import com.digitalwallet.wallet.dto.WalletTransferRequest;
import com.digitalwallet.wallet.exception.InvalidIdempotencyKeyException;
import com.digitalwallet.wallet.service.WalletTransactionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets/me")
public class WalletTransactionController {

	private final WalletTransactionService walletTransactionService;

	public WalletTransactionController(WalletTransactionService walletTransactionService) {
		this.walletTransactionService = walletTransactionService;
	}

	@GetMapping("/transactions")
	public WalletTransactionHistoryResponse history(@AuthenticationPrincipal Jwt jwt,
			@RequestParam(defaultValue = "0") @Min(0) @Max(1000000) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return walletTransactionService.history(UUID.fromString(jwt.getSubject()), page, size);
	}

	@PostMapping(path = "/deposits", consumes = MediaType.APPLICATION_JSON_VALUE)
	public WalletTransactionResponse deposit(@AuthenticationPrincipal Jwt jwt,
			@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody WalletTransactionRequest request) {
		return walletTransactionService.deposit(UUID.fromString(jwt.getSubject()), parseKey(key), request.amount());
	}

	@PostMapping(path = "/withdrawals", consumes = MediaType.APPLICATION_JSON_VALUE)
	public WalletTransactionResponse withdraw(@AuthenticationPrincipal Jwt jwt,
			@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody WalletTransactionRequest request) {
		return walletTransactionService.withdraw(UUID.fromString(jwt.getSubject()), parseKey(key), request.amount());
	}

	@PostMapping(path = "/transfers", consumes = MediaType.APPLICATION_JSON_VALUE)
	public WalletTransactionResponse transfer(@AuthenticationPrincipal Jwt jwt,
			@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody WalletTransferRequest request) {
		return walletTransactionService.transfer(UUID.fromString(jwt.getSubject()), parseKey(key),
				request.recipientWalletNumber(), request.amount());
	}

	private UUID parseKey(String value) {
		if (!value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
			throw new InvalidIdempotencyKeyException();
		}
		return UUID.fromString(value);
	}
}
