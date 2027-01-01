package com.digitalwallet.payment.payment.dto;

import java.util.List;

public record PaymentHistoryResponse(List<PaymentResponse> items, int page, int size, boolean hasNext) {
}
