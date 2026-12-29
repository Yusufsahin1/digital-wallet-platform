package com.digitalwallet.payment.merchant.entity;

import java.time.Instant;
import java.util.UUID;

import com.digitalwallet.payment.merchant.enums.ApplicationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

@Entity
@Table(name = "merchant_applications")
public class MerchantApplication {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false)
	private UUID userId;

	@Column(nullable = false, length = 150)
	private String businessName;

	@Column(nullable = false, length = 500)
	private String businessDescription;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ApplicationStatus status;

	@Column(length = 500)
	private String rejectionReason;

	private UUID reviewedBy;
	private Instant reviewedAt;

	@CreationTimestamp
	@Column(nullable = false, updatable = false)
	private Instant createdAt;

	protected MerchantApplication() {
	}

	public MerchantApplication(UUID userId, String businessName, String businessDescription) {
		this.userId = userId;
		this.businessName = businessName;
		this.businessDescription = businessDescription;
		this.status = ApplicationStatus.PENDING;
	}
}
