package com.digitalwallet.wallet.config;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class WalletPaymentSecurityConfig {

	private static final String PAYMENTS = "/internal/v1/payments";
	private static final String REFUNDS = "/internal/v1/refunds";
	private static final String PAYMENT_SERVICE = "payment-service";
	private static final Duration MAX_TOKEN_LIFETIME = Duration.ofSeconds(60);

	@Bean
	@Order(1)
	SecurityFilterChain walletPaymentEndpoints(HttpSecurity http,
			@Value("${wallet.payment-service-public-key}") String publicKey) throws Exception {
		JwtDecoder decoder = paymentTokenDecoder(publicKey);
		var authorities = new JwtGrantedAuthoritiesConverter();
		authorities.setAuthoritiesClaimName("scope");
		var converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(authorities);

		return http.securityMatcher(PAYMENTS, PAYMENTS + "/**", REFUNDS, REFUNDS + "/**")
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.csrf(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.authorizeHttpRequests(auth -> auth
						.requestMatchers(HttpMethod.POST, PAYMENTS).hasAuthority("SCOPE_payments.write")
						.requestMatchers(HttpMethod.POST, REFUNDS).hasAuthority("SCOPE_refunds.write")
						.requestMatchers(HttpMethod.GET, PAYMENTS + "/{paymentId}").hasAuthority("SCOPE_payments.read")
						.requestMatchers(HttpMethod.GET, REFUNDS + "/{refundId}").hasAuthority("SCOPE_refunds.read")
						.anyRequest().denyAll())
				.oauth2ResourceServer(resource -> resource.jwt(jwt -> jwt
						.decoder(decoder).jwtAuthenticationConverter(converter)))
				.build();
	}

	private static JwtDecoder paymentTokenDecoder(String publicKey) throws GeneralSecurityException {
		if (publicKey.isBlank()) {
			return token -> {
				throw new BadJwtException("Payment service public key is not configured");
			};
		}
		var spec = new X509EncodedKeySpec(Base64.getDecoder().decode(publicKey));
		var rsa = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
		var decoder = NimbusJwtDecoder.withPublicKey(rsa).signatureAlgorithm(SignatureAlgorithm.RS256).build();

		var timestamps = new JwtTimestampValidator(Duration.ZERO);
		timestamps.setAllowEmptyExpiryClaim(false);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamps,
				new JwtIssuerValidator(PAYMENT_SERVICE), new JwtAudienceValidator("wallet-service"),
				new JwtClaimValidator<String>("sub", PAYMENT_SERVICE::equals),
				WalletPaymentSecurityConfig::validateLifetime));
		return decoder;
	}

	private static OAuth2TokenValidatorResult validateLifetime(Jwt jwt) {
		Instant issued = jwt.getIssuedAt();
		Instant expiry = jwt.getExpiresAt();
		Instant now = Instant.now();
		if (issued == null || expiry == null || issued.isAfter(now) || !expiry.isAfter(now)
				|| Duration.between(issued, expiry).compareTo(MAX_TOKEN_LIFETIME) > 0) {
			return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid service token lifetime", null));
		}
		return OAuth2TokenValidatorResult.success();
	}
}
