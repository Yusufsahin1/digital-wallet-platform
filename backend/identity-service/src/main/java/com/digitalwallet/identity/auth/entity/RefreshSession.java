package com.digitalwallet.identity.auth.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "refresh_sessions")
public class RefreshSession {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, updatable = false)
	private UUID userId;

	@Column(nullable = false)
	private UUID tokenId;

	@Column(nullable = false, updatable = false)
	private Instant expiresAt;

	protected RefreshSession() {
	}

	public RefreshSession(UUID userId, Instant expiresAt) {
		this.userId = userId;
		this.expiresAt = expiresAt;
		rotate();
	}

	public void rotate() {
		tokenId = UUID.randomUUID();
	}

	public UUID getId() {
		return id;
	}

	public UUID getUserId() {
		return userId;
	}

	public UUID getTokenId() {
		return tokenId;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}
}
