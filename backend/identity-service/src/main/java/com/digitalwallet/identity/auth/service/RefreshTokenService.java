package com.digitalwallet.identity.auth.service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.digitalwallet.identity.auth.dto.LoginResponse;
import com.digitalwallet.identity.auth.dto.SessionTokens;
import com.digitalwallet.identity.auth.entity.RefreshSession;
import com.digitalwallet.identity.auth.repository.RefreshSessionRepository;
import com.digitalwallet.identity.user.enums.UserStatus;
import com.digitalwallet.identity.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefreshTokenService {

	private static final List<String> AUDIENCE = List.of("identity-refresh");

	private final RefreshSessionRepository refreshSessionRepository;
	private final UserRepository userRepository;
	private final AccessTokenService accessTokenService;
	private final JwtEncoder jwtEncoder;
	private final JwtDecoder refreshTokenDecoder;
	private final String issuer;
	private final Duration lifetime;

	public RefreshTokenService(RefreshSessionRepository refreshSessionRepository, UserRepository userRepository,
			AccessTokenService accessTokenService, JwtEncoder jwtEncoder,
			@Qualifier("refreshTokenDecoder") JwtDecoder refreshTokenDecoder,
			@Value("${identity.jwt.issuer}") String issuer, @Value("${identity.refresh.lifetime}") Duration lifetime) {
		this.refreshSessionRepository = refreshSessionRepository;
		this.userRepository = userRepository;
		this.accessTokenService = accessTokenService;
		this.jwtEncoder = jwtEncoder;
		this.refreshTokenDecoder = refreshTokenDecoder;
		this.issuer = issuer;
		this.lifetime = lifetime;
	}

	@Transactional
	public SessionTokens start(Authentication authentication) {
		var response = accessTokenService.issue(authentication);
		var expiresAt = Instant.now().plus(lifetime).truncatedTo(ChronoUnit.SECONDS);
		var session = new RefreshSession(UUID.fromString(authentication.getName()), expiresAt);
		return issue(refreshSessionRepository.save(session), response);
	}

	@Transactional
	public Optional<SessionTokens> refresh(String token) {
		return lockSession(token).flatMap(session -> {
			var account = userRepository.findById(session.getUserId());
			if (account.isEmpty() || account.get().getStatus() != UserStatus.ACTIVE) {
				refreshSessionRepository.delete(session);
				return Optional.empty();
			}
			session.rotate();
			var accessToken = accessTokenService.issue(session.getUserId(), account.get().getRole());
			return Optional.of(issue(session, accessToken));
		});
	}

	@Transactional
	public void logout(String token) {
		lockSession(token).ifPresent(refreshSessionRepository::delete);
	}

	@Scheduled(cron = "@hourly")
	@Transactional
	public void removeExpiredSessions() {
		refreshSessionRepository.deleteExpired(Instant.now());
	}

	private Optional<RefreshSession> lockSession(String token) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		Jwt jwt;
		UUID sessionId;
		try {
			jwt = refreshTokenDecoder.decode(token);
			if (!issuer.equals(jwt.getClaimAsString("iss")) || !AUDIENCE.equals(jwt.getAudience())
					|| !"refresh".equals(jwt.getClaimAsString("token_use"))
					|| jwt.getExpiresAt() == null || jwt.getClaimAsString("sid") == null) {
				return Optional.empty();
			}
			sessionId = UUID.fromString(jwt.getClaimAsString("sid"));
		} catch (JwtException | IllegalArgumentException invalidToken) {
			return Optional.empty();
		}

		var locked = refreshSessionRepository.findForUpdateById(sessionId);
		if (locked.isEmpty() || !locked.get().getUserId().toString().equals(jwt.getSubject())) {
			return Optional.empty();
		}

		var session = locked.get();
		// A signed but superseded token revokes this session. Return normally to commit the deletion.
		if (!session.getTokenId().toString().equals(jwt.getId())
				|| !session.getExpiresAt().isAfter(Instant.now())
				|| !session.getExpiresAt().equals(jwt.getExpiresAt())) {
			refreshSessionRepository.delete(session);
			return Optional.empty();
		}
		return locked;
	}

	private SessionTokens issue(RefreshSession session, LoginResponse response) {
		var claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject(session.getUserId().toString())
				.audience(AUDIENCE)
				.issuedAt(Instant.now())
				.expiresAt(session.getExpiresAt())
				.id(session.getTokenId().toString())
				.claim("token_use", "refresh")
				.claim("sid", session.getId().toString())
				.build();
		var header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").build();
		var jwt = jwtEncoder.encode(JwtEncoderParameters.from(header, claims));
		return new SessionTokens(response, jwt.getTokenValue(), session.getExpiresAt());
	}
}
