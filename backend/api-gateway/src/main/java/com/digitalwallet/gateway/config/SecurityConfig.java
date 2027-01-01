package com.digitalwallet.gateway.config;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.authentication.HttpStatusServerEntryPoint;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Bean
	ReactiveJwtDecoder accessTokenDecoder(@Value("${identity.jwt.jwk-set-uri}") String jwkSetUri,
			@Value("${identity.jwt.issuer}") String issuer, @Value("${identity.jwt.audience}") String audience) {
		var decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwkSetUri)
				.jwsAlgorithm(SignatureAlgorithm.RS256).build();
		var timestamps = new JwtTimestampValidator(Duration.ZERO);
		timestamps.setAllowEmptyExpiryClaim(false);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
				timestamps, new JwtIssuerValidator(issuer), new JwtAudienceValidator(audience),
				new JwtClaimValidator<String>("sub", SecurityConfig::isAccountId),
				jwt -> jwt.hasClaim("token_use")
						? OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))
						: OAuth2TokenValidatorResult.success()));
		return decoder;
	}

	private static boolean isAccountId(String subject) {
		try {
			return subject != null && UUID.fromString(subject).toString().equals(subject);
		} catch (IllegalArgumentException exception) {
			return false;
		}
	}

	@Bean
	@Order(1)
	SecurityWebFilterChain protectedEndpoints(ServerHttpSecurity http, ReactiveJwtDecoder decoder) {
		return stateless(http)
				.securityMatcher(ServerWebExchangeMatchers.matchers(
						ServerWebExchangeMatchers.pathMatchers(HttpMethod.GET, "/api/v1/users/me", "/api/v1/wallets/me",
								"/api/v1/wallets/me/transactions", "/api/v1/merchant-applications/me",
								"/api/v1/admin/merchant-applications", "/api/v1/payments"),
						ServerWebExchangeMatchers.pathMatchers(HttpMethod.POST, "/api/v1/wallets",
								"/api/v1/wallets/me/deposits", "/api/v1/wallets/me/withdrawals",
								"/api/v1/wallets/me/transfers", "/api/v1/merchant-applications", "/api/v1/payments",
								"/api/v1/payments/{paymentId}/refunds",
								"/api/v1/admin/merchant-applications/{id}/approve",
								"/api/v1/admin/merchant-applications/{id}/reject")))
				.authorizeExchange(auth -> auth.anyExchange().authenticated())
				.oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt.jwtDecoder(decoder)))
				.build();
	}

	@Bean
	SecurityWebFilterChain publicEndpoints(ServerHttpSecurity http) {
		// An expired access token must not prevent cookie-based refresh or logout.
		String[] paths = {"/api/v1/auth/register/customer", "/api/v1/auth/register/merchant",
				"/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout"};
		return stateless(http)
				.authorizeExchange(auth -> auth
						.pathMatchers(HttpMethod.POST, paths).permitAll()
						.pathMatchers(HttpMethod.OPTIONS, paths).permitAll()
						.anyExchange().denyAll())
				.exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusServerEntryPoint(HttpStatus.NOT_FOUND)))
				.build();
	}

	private ServerHttpSecurity stateless(ServerHttpSecurity http) {
		return http.securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
				.requestCache(ServerHttpSecurity.RequestCacheSpec::disable)
				.csrf(ServerHttpSecurity.CsrfSpec::disable)
				.logout(ServerHttpSecurity.LogoutSpec::disable);
	}
}
