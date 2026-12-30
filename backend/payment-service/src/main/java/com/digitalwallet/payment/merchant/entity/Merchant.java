package com.digitalwallet.payment.merchant.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "merchants")
public class Merchant {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false)
	private UUID userId;

	@Column(nullable = false)
	private UUID applicationId;

	@Column(nullable = false, length = 12)
	private String merchantCode;

	@Column(nullable = false, length = 150)
	private String businessName;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	protected Merchant() {
	}

	Merchant(UUID userId, UUID applicationId, String businessName, String merchantCode) {
		this.userId = userId;
		this.applicationId = applicationId;
		this.businessName = businessName;
		this.merchantCode = merchantCode;
	}
}
