package com.digitalwallet.identity.auth.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.digitalwallet.identity.auth.dto.LoginResponse;
import com.digitalwallet.identity.user.enums.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

@Service
public class AccessTokenService {

	private final JwtEncoder jwtEncoder;
	private final String issuer;
	private final String audience;
	private final Duration lifetime;

	public AccessTokenService(JwtEncoder jwtEncoder, @Value("${identity.jwt.issuer}") String issuer,
			@Value("${identity.jwt.audience}") String audience, @Value("${identity.jwt.lifetime}") Duration lifetime) {
		this.jwtEncoder = jwtEncoder;
		this.issuer = issuer;
		this.audience = audience;
		this.lifetime = lifetime;
	}

	LoginResponse issue(Authentication authentication) {
		return issue(UUID.fromString(authentication.getName()), extractRole(authentication));
	}

	LoginResponse issue(UUID userId, UserRole role) {
		Instant now = Instant.now();

		var claims = JwtClaimsSet.builder()
				.issuer(issuer)
				.subject(userId.toString())
				.audience(List.of(audience))
				.issuedAt(now)
				.expiresAt(now.plus(lifetime))
				.id(UUID.randomUUID().toString())
				.claim("role", role.name())
				.build();

		var header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").build();
		var jwt = jwtEncoder.encode(JwtEncoderParameters.from(header, claims));
		return new LoginResponse(jwt.getTokenValue(), "Bearer", lifetime.toSeconds());
	}

	private UserRole extractRole(Authentication authentication) {
		var roles = authentication.getAuthorities().stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority.startsWith("ROLE_"))
				.map(authority -> UserRole.valueOf(authority.substring("ROLE_".length())))
				.toList();

		if (!authentication.isAuthenticated() || roles.size() != 1) {
			throw new IllegalStateException("Expected an authenticated account with one role");
		}
		return roles.getFirst();
	}
}
