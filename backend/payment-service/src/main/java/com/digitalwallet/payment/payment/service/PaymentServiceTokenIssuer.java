package com.digitalwallet.payment.payment.service;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PaymentServiceTokenIssuer {

	private static final String PAYMENT_SERVICE = "payment-service";
	private final RSAPrivateKey signingKey;

	public PaymentServiceTokenIssuer(@Value("${payment.wallet.service-jwt-private-key}") String privateKey)
			throws GeneralSecurityException {
		if (privateKey.isBlank()) {
			signingKey = null;
		} else {
			var spec = new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey));
			signingKey = (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(spec);
			if (signingKey.getModulus().bitLength() < 2048) {
				throw new IllegalArgumentException("Payment signing key must be at least 2048 bits");
			}
		}
	}

	public String issue(String scope) {
		if (signingKey == null) {
			throw new IllegalStateException("Payment service signing key is not configured");
		}
		Instant now = Instant.now();
		var claims = new JWTClaimsSet.Builder()
				.issuer(PAYMENT_SERVICE)
				.subject(PAYMENT_SERVICE)
				.audience("wallet-service")
				.issueTime(Date.from(now))
				.expirationTime(Date.from(now.plusSeconds(60)))
				.claim("scope", scope)
				.build();
		var token = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
		try {
			token.sign(new RSASSASigner(signingKey));
			return token.serialize();
		} catch (JOSEException exception) {
			throw new IllegalStateException("Could not sign Payment service token", exception);
		}
	}
}
