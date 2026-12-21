package com.digitalwallet.identity.config;

import com.digitalwallet.identity.user.enums.UserStatus;
import com.digitalwallet.identity.user.repository.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
public class AuthenticationConfig {

	@Bean
	UserDetailsService userDetailsService(UserRepository userRepository) {
		return email -> {
			var account = userRepository.findLoginDetailsByEmail(email)
					.orElseThrow(() -> new UsernameNotFoundException("Account not found"));
			// Use the stable account ID as the authenticated principal.
			return User.withUsername(account.getId().toString())
					.password(account.getPasswordHash())
					.roles(account.getRole().name())
					.disabled(account.getStatus() != UserStatus.ACTIVE)
					.build();
		};
	}

	@Bean
	AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
		var provider = new DaoAuthenticationProvider(userDetailsService);
		provider.setPasswordEncoder(passwordEncoder);
		provider.setForcePrincipalAsString(true);
		provider.setAlwaysPerformAdditionalChecksOnUser(true);
		return new ProviderManager(provider);
	}
}
