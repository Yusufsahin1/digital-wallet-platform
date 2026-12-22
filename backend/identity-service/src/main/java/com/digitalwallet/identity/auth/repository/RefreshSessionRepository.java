package com.digitalwallet.identity.auth.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.identity.auth.entity.RefreshSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RefreshSessionRepository extends JpaRepository<RefreshSession, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<RefreshSession> findForUpdateById(UUID id);

	@Modifying
	@Query("delete from RefreshSession session where session.expiresAt <= :now")
	int deleteExpired(Instant now);
}
