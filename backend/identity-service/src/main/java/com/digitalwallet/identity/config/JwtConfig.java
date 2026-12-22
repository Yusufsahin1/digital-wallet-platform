package com.digitalwallet.identity.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@Configuration(proxyBeanMethods = false)
public class JwtConfig {

	@Bean
	KeyPair signingKeys(@Value("${identity.jwt.key-directory}") String directory)
			throws GeneralSecurityException, IOException {
		if (directory.isBlank()) {
			return generateKeys();
		}

		Path file = Files.createDirectories(Path.of(directory)).resolve("identity.key");
		if (Files.notExists(file)) {
			KeyPair keys = generateKeys();
			if (Files.getFileAttributeView(file.getParent(), PosixFileAttributeView.class) != null) {
				Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
			} else {
				Files.createFile(file);
			}
			Files.write(file, keys.getPrivate().getEncoded());
			return keys;
		}

		KeyFactory factory = KeyFactory.getInstance("RSA");
		var privateKey = (RSAPrivateCrtKey) factory.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(file)));
		var publicKey = factory.generatePublic(new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
		return new KeyPair(publicKey, privateKey);
	}

	private KeyPair generateKeys() throws GeneralSecurityException {
		var generator = KeyPairGenerator.getInstance("RSA");
		generator.initialize(3072);
		return generator.generateKeyPair();
	}

	@Bean
	NimbusJwtDecoder refreshTokenDecoder(KeyPair signingKeys) {
		return NimbusJwtDecoder.withPublicKey((RSAPublicKey) signingKeys.getPublic())
				.signatureAlgorithm(SignatureAlgorithm.RS256).build();
	}

	@Bean
	JwtEncoder jwtEncoder(KeyPair signingKeys) {
		return NimbusJwtEncoder.withKeyPair((RSAPublicKey) signingKeys.getPublic(),
				(RSAPrivateKey) signingKeys.getPrivate()).algorithm(SignatureAlgorithm.RS256).build();
	}
}
