package com.digitalwallet.payment.config;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Bean
	JwtDecoder accessTokenDecoder(@Value("${identity.jwt.jwk-set-uri}") String jwkSetUri,
			@Value("${identity.jwt.issuer}") String issuer, @Value("${identity.jwt.audience}") String audience) {
		var decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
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
	SecurityFilterChain paymentEndpoints(HttpSecurity http, JwtDecoder decoder) throws Exception {
		var converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(jwt -> jwt.getClaim("role") instanceof String role
				? List.of(new SimpleGrantedAuthority("ROLE_" + role)) : List.of());

		return http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.authorizeHttpRequests(auth -> auth
						.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
						.requestMatchers(HttpMethod.OPTIONS, "/api/v1/merchant-applications").permitAll()
						.requestMatchers(HttpMethod.GET, "/api/v1/payments").hasAnyRole("CUSTOMER", "MERCHANT")
						.requestMatchers(HttpMethod.POST, "/api/v1/payments").hasRole("CUSTOMER")
						.requestMatchers(HttpMethod.POST, "/api/v1/payments/{paymentId}/refunds").hasRole("MERCHANT")
						.requestMatchers(HttpMethod.POST, "/api/v1/merchant-applications").hasRole("MERCHANT")
						.requestMatchers(HttpMethod.GET, "/api/v1/merchant-applications/me").hasRole("MERCHANT")
						.requestMatchers(HttpMethod.GET, "/api/v1/admin/merchant-applications").hasRole("ADMIN")
						.requestMatchers(HttpMethod.POST, "/api/v1/admin/merchant-applications/{id}/approve",
								"/api/v1/admin/merchant-applications/{id}/reject").hasRole("ADMIN")
						.anyRequest().denyAll())
				.oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt
						.decoder(decoder).jwtAuthenticationConverter(converter)))
				.build();
	}
}
