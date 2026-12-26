package com.digitalwallet.wallet.controller;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

import com.digitalwallet.wallet.dto.WalletResponse;
import com.digitalwallet.wallet.enums.WalletType;
import com.digitalwallet.wallet.service.WalletService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {

	private final WalletService walletService;

	public WalletController(WalletService walletService) {
		this.walletService = walletService;
	}

	@PostMapping
	public ResponseEntity<?> open(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) throws IOException {
		if (request.getInputStream().read() != -1) {
			return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(
					HttpStatus.BAD_REQUEST, "Wallet creation requires an empty request body."));
		}
		UUID userId = UUID.fromString(jwt.getSubject());
		WalletType type = WalletType.valueOf(jwt.getClaimAsString("role"));
		return ResponseEntity.created(URI.create("/api/v1/wallets/me")).body(walletService.openWallet(userId, type));
	}

	@GetMapping("/me")
	public WalletResponse current(@AuthenticationPrincipal Jwt jwt) {
		return walletService.current(UUID.fromString(jwt.getSubject()));
	}
}
