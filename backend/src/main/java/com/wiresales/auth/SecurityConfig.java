package com.wiresales.auth;

import com.wiresales.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Stateless JWT security. Public: login, refresh, logout, health (and OpenAPI docs, which are disabled outside the dev
 * profile). Everything else needs a valid access token. Manager-only rules are enforced in services through
 * {@link CurrentUserProvider#requireManager()}, not by URL.
 */
@Configuration
@EnableWebSecurity
class SecurityConfig {

	/**
	 * Bcrypt cost 12 in production, as the spec says. Integration tests lower it (property
	 * {@code app.security.bcrypt-strength}) only to keep the suite fast; never lower it in a deployed profile.
	 */
	@Bean
	PasswordEncoder passwordEncoder(@Value("${app.security.bcrypt-strength:12}") int strength) {
		return new BCryptPasswordEncoder(strength);
	}

	/** Login is handled by AuthService. This bean only stops Boot from generating a default user with a random password. */
	@Bean
	AuthenticationManager authenticationManager() {
		return authentication -> {
			throw new AuthenticationServiceException("Username/password authentication is handled by AuthService.");
		};
	}

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwt, CurrentUserCache cache,
			ErrorWriter errors) throws Exception {
		http.csrf(AbstractHttpConfigurer::disable)
			.cors(Customizer.withDefaults())
			.httpBasic(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth
				.requestMatchers("/api/auth/login", "/api/auth/refresh", "/api/auth/logout").permitAll()
				.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
				.requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
				.anyRequest().authenticated())
			.exceptionHandling(e -> e
				.authenticationEntryPoint((request, response, ex) -> {
					Object reason = request.getAttribute(JwtAuthenticationFilter.ERROR_ATTRIBUTE);
					errors.write(response, reason instanceof ApiException api ? api : ApiException.unauthenticated());
				})
				.accessDeniedHandler((request, response, ex) -> errors.write(response, ApiException.forbidden())))
			.addFilterBefore(new JwtAuthenticationFilter(jwt, cache, errors), UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}
}
