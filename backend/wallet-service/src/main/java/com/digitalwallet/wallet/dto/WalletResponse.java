package com.digitalwallet.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.digitalwallet.wallet.entity.Wallet;
import com.digitalwallet.wallet.enums.WalletStatus;
import com.digitalwallet.wallet.enums.WalletType;

public record WalletResponse(UUID id, String walletNumber, WalletType walletType, BigDecimal balance,
		String currency, WalletStatus status, Instant createdAt) {

	public static WalletResponse from(Wallet wallet) {
		return new WalletResponse(wallet.getId(), wallet.getWalletNumber(), wallet.getWalletType(),
				wallet.getBalance(), wallet.getCurrency(), wallet.getStatus(), wallet.getCreatedAt());
	}
}
