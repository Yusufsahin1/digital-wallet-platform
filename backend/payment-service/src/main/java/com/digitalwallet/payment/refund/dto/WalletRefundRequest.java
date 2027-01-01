package com.digitalwallet.payment.refund.dto;

import java.util.UUID;

public record WalletRefundRequest(UUID refundId, UUID paymentId) {
}
