package com.digitalwallet.payment.reconciliation.repository;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationRepository {

	private final JdbcTemplate jdbcTemplate;
	private final Duration minimumAge;

	public ReconciliationRepository(JdbcTemplate jdbcTemplate,
			@Value("${payment.reconciliation.minimum-age}") Duration minimumAge) {
		if (!minimumAge.isPositive()) {
			throw new IllegalArgumentException("Reconciliation minimum age must be positive");
		}
		this.jdbcTemplate = jdbcTemplate;
		this.minimumAge = minimumAge;
	}

	public Optional<UUID> claimPayment(OffsetDateTime cutoff) {
		return claim("payments", cutoff);
	}

	public Optional<UUID> claimRefund(OffsetDateTime cutoff) {
		return claim("refunds", cutoff);
	}

	// Reserve one retry before HTTP. A crash leaves the row eligible again after the delay.
	private Optional<UUID> claim(String table, OffsetDateTime cutoff) {
		String sql = """
				with due as (
				    select id, least(coalesce(retry_delay * 2, interval '1 minute'), interval '15 minutes') as delay
				    from %1$s
				    where status = 'PENDING' and created_at <= ?
				      and coalesce(next_check_at, created_at) <= ?
				    order by coalesce(next_check_at, created_at), id
				    limit 1 for update skip locked
				)
				update %1$s as target
				set retry_delay = due.delay, next_check_at = greatest(current_timestamp, ?) + due.delay
				from due where target.id = due.id
				returning target.id
				""".formatted(table);
		return jdbcTemplate.queryForList(sql, UUID.class, cutoff.minus(minimumAge), cutoff, cutoff)
				.stream().findFirst();
	}
}
