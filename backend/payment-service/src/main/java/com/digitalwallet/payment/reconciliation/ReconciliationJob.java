package com.digitalwallet.payment.reconciliation;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.digitalwallet.payment.payment.service.WalletPostingService;
import com.digitalwallet.payment.reconciliation.repository.ReconciliationRepository;
import com.digitalwallet.payment.refund.service.RefundService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
public class ReconciliationJob {

	private static final Logger log = LoggerFactory.getLogger(ReconciliationJob.class);

	private final ReconciliationRepository reconciliationRepository;
	private final WalletPostingService walletPostingService;
	private final RefundService refundService;
	private final int batchSize;

	public ReconciliationJob(ReconciliationRepository reconciliationRepository,
			WalletPostingService walletPostingService, RefundService refundService,
			@Value("${payment.reconciliation.batch-size}") int batchSize) {
		if (batchSize < 1) {
			throw new IllegalArgumentException("Reconciliation batch size must be positive");
		}
		this.reconciliationRepository = reconciliationRepository;
		this.walletPostingService = walletPostingService;
		this.refundService = refundService;
		this.batchSize = batchSize;
	}

	@Scheduled(fixedDelayString = "${payment.reconciliation.interval}",
			initialDelayString = "${payment.reconciliation.interval}")
	public void run() {
		OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC);
		for (int i = 0; i < batchSize; i++) {
			Optional<UUID> payment = reconciliationRepository.claimPayment(cutoff);
			Optional<UUID> refund = reconciliationRepository.claimRefund(cutoff);
			if (payment.isEmpty() && refund.isEmpty()) {
				break;
			}
			payment.ifPresent(id -> reconcile("payment", id, walletPostingService::reconcile));
			refund.ifPresent(id -> reconcile("refund", id, refundService::reconcile));
		}
	}

	private void reconcile(String operation, UUID id, Consumer<UUID> action) {
		try {
			action.accept(id);
		} catch (RuntimeException exception) {
			log.warn("Could not reconcile {} {} ({})", operation, id, exception.getClass().getSimpleName());
		}
	}
}
