package com.digitalwallet.wallet.outbox.entity;

import java.util.UUID;

import com.digitalwallet.wallet.outbox.FinancialEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

	@Id
	private UUID id;

	@Column(name = "transaction_id", nullable = false, updatable = false)
	private UUID transactionId;

	@Column(name = "event_type", nullable = false, updatable = false, length = 32)
	private String eventType;

	@Column(name = "partition_key", nullable = false, updatable = false)
	private UUID partitionKey;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, updatable = false)
	private String payload;

	protected OutboxEvent() {
	}

	public OutboxEvent(FinancialEvent event, String payload) {
		this.id = event.eventId();
		this.transactionId = event.transactionId();
		this.eventType = event.eventType();
		this.partitionKey = event.partitionKey();
		this.payload = payload;
	}
}
