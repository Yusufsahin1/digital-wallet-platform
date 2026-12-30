package com.digitalwallet.payment.merchant.dto;

import java.util.List;

public record PendingApplications(List<ApplicationResponse> items, int page, int size, boolean hasNext) {
}
