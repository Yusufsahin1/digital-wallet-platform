package com.digitalwallet.identity.auth.controller;

import java.util.Map;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class JwksController {

	private final JWKSet keys;

	public JwksController(RSAKey publicSigningKey) {
		this.keys = new JWKSet(publicSigningKey.toPublicJWK());
	}

	@GetMapping("/.well-known/jwks.json")
	public Map<String, Object> jwks() {
		return keys.toJSONObject();
	}
}
