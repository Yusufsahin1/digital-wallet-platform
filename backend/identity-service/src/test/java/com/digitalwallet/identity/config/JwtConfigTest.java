package com.digitalwallet.identity.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtConfigTest {

	private final JwtConfig config = new JwtConfig();

	@Test
	void reusesSigningKeyAcrossRestarts(@TempDir Path directory) throws Exception {
		var original = config.signingKeys(directory.toString());
		var reloaded = config.signingKeys(directory.toString());
		assertThat(reloaded.getPublic()).isEqualTo(original.getPublic());
	}

	@Test
	void refusesToReplaceAnUnreadableKey(@TempDir Path directory) throws Exception {
		Path file = Files.writeString(directory.resolve("identity.key"), "bad key");
		assertThatThrownBy(() -> config.signingKeys(directory.toString())).isInstanceOf(GeneralSecurityException.class);
		assertThat(Files.readString(file)).isEqualTo("bad key");
	}
}
