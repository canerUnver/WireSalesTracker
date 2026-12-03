package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.MutableClock;
import com.wiresales.auth.AuthDtos.AuthResponse;
import com.wiresales.auth.AuthDtos.LoginRequest;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.setting.AuthSettings;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import com.wiresales.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AuthServiceTest {

	private static final Instant T0 = Instant.parse("2026-11-09T09:00:00Z");
	private static final String PASSWORD = "copper wire roll 2026";

	private final Map<UUID, RefreshToken> store = new HashMap<>();
	private final UserRepository users = mock(UserRepository.class);
	private final RefreshTokenRepository tokens = mock(RefreshTokenRepository.class);
	private final LoginAttemptService attempts = mock(LoginAttemptService.class);
	private final CurrentUserCache cache = mock(CurrentUserCache.class);
	private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
	private final AuthSettings settings = mock(AuthSettings.class);
	private final MutableClock clock = new MutableClock(T0, com.wiresales.common.BusinessClock.ZONE);
	private final PasswordService passwords = new PasswordService(new BCryptPasswordEncoder(4));
	private AuthService service;
	private AppUser rep;

	@BeforeEach
	void setUp() {
		when(settings.accessTokenLifetime()).thenReturn(Duration.ofMinutes(15));
		when(settings.refreshReuseGrace()).thenReturn(Duration.ofSeconds(60));
		when(settings.refreshTokenLifetime()).thenReturn(Duration.ofDays(30));
		when(settings.temporaryPasswordLifetime()).thenReturn(Duration.ofHours(72));

		when(tokens.save(any(RefreshToken.class))).thenAnswer(inv -> {
			RefreshToken t = inv.getArgument(0);
			if (t.getId() == null) {
				ReflectionTestUtils.setField(t, "id", UUID.randomUUID());
			}
			store.put(t.getId(), t);
			return t;
		});
		when(tokens.findById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(store.get(inv.<UUID>getArgument(0))));
		when(tokens.findByTokenHash(anyString())).thenAnswer(inv -> store.values().stream()
				.filter(t -> t.getTokenHash().equals(inv.getArgument(0))).findFirst());
		when(tokens.revokeAllActive(any(UUID.class), any(Instant.class))).thenAnswer(inv -> {
			store.values().stream().filter(t -> t.getUserId().equals(inv.getArgument(0)))
					.forEach(t -> t.revoke(inv.getArgument(1)));
			return 0;
		});

		rep = new AppUser("rep@example.com", "Rep One", Role.REP, passwords.hash(PASSWORD), null, T0);
		rep.setSeedPassword(rep.getPasswordHash(), T0);
		ReflectionTestUtils.setField(rep, "id", UUID.randomUUID());
		when(users.findByEmail("rep@example.com")).thenReturn(Optional.of(rep));
		when(users.findById(rep.getId())).thenReturn(Optional.of(rep));

		JwtService jwt = new JwtService("unit-test-secret-unit-test-secret-1234", clock);
		service = new AuthService(users, tokens, passwords, jwt, attempts, cache, currentUser, settings,
				new BusinessClock(clock));
	}

	private AuthResponse login() {
		return service.login(new LoginRequest("rep@example.com", PASSWORD, "iPhone"), "1.1.1.1");
	}

	private static String code(Throwable t) {
		return ((ApiException) t).code();
	}

	@Test
	void loginSucceedsStoresOnlyTheHashAndClearsFailures() {
		AuthResponse res = login();

		assertThat(res.user().email()).isEqualTo("rep@example.com");
		assertThat(store).hasSize(1);
		RefreshToken stored = store.values().iterator().next();
		assertThat(stored.getTokenHash()).hasSize(64).isNotEqualTo(res.refreshToken());
		assertThat(stored.getExpiresAt()).isEqualTo(T0.plus(Duration.ofDays(30)));
		assertThat(stored.getDeviceName()).isEqualTo("iPhone");
		verify(attempts).clearEmail("rep@example.com");
		assertThat(rep.getLastLoginAt()).isEqualTo(T0);
	}

	@Test
	void unknownEmailAndWrongPasswordBothCountAsFailureWithTheSameError() {
		when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

		Throwable unknown = org.assertj.core.api.Assertions.catchThrowable(
				() -> service.login(new LoginRequest("nobody@example.com", PASSWORD, null), "1.1.1.1"));
		Throwable wrong = org.assertj.core.api.Assertions.catchThrowable(
				() -> service.login(new LoginRequest("rep@example.com", "wrong wrong wrong", null), "1.1.1.1"));

		assertThat(code(unknown)).isEqualTo("INVALID_CREDENTIALS");
		assertThat(unknown).hasMessage(wrong.getMessage());
		verify(attempts).recordFailure("nobody@example.com", "1.1.1.1");
		verify(attempts).recordFailure("rep@example.com", "1.1.1.1");
	}

	@Test
	void lockedEmailStopsBeforeThePasswordIsChecked() {
		org.mockito.Mockito.doThrow(ApiException.tooManyAttempts(600)).when(attempts)
				.assertLoginAllowed("rep@example.com", "1.1.1.1");

		assertThatThrownBy(this::login).satisfies(e -> assertThat(code(e)).isEqualTo("TOO_MANY_ATTEMPTS"));
		assertThat(store).isEmpty();
		verify(attempts, never()).recordFailure(any(), any());
	}

	@Test
	void inactiveUserGetsAccountDisabledAndNoTokens() {
		rep.changeActive(false, T0);

		assertThatThrownBy(this::login).satisfies(e -> assertThat(code(e)).isEqualTo("ACCOUNT_DISABLED"));
		assertThat(store).isEmpty();
	}

	@Test
	void expiredTemporaryPasswordIsRejectedOnlyAfterThePasswordMatched() {
		rep.setTemporaryPassword(passwords.hash("Temp1234abcd"), T0.plus(Duration.ofHours(72)), T0);
		clock.advance(Duration.ofHours(73));

		assertThatThrownBy(() -> service.login(new LoginRequest("rep@example.com", "Temp1234abcd", null), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("TEMPORARY_PASSWORD_EXPIRED"));
		assertThatThrownBy(() -> service.login(new LoginRequest("rep@example.com", "wrong wrong wrong", null), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_CREDENTIALS"));
	}

	@Test
	void nfdPasswordMatchesAfterBeingSetInNfc() {
		String nfc = "şifre çok güzel olsun"; // composed forms
		String nfd = java.text.Normalizer.normalize(nfc, java.text.Normalizer.Form.NFD);
		assertThat(nfd).isNotEqualTo(nfc);
		rep.setSeedPassword(passwords.hash(nfc), T0);

		assertThat(service.login(new LoginRequest("rep@example.com", nfd, null), "ip").accessToken()).isNotBlank();
	}

	@Test
	void refreshRotatesAndRevokesTheOldToken() {
		AuthResponse first = login();

		AuthResponse second = service.refresh(first.refreshToken(), "ip");

		assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());
		RefreshToken old = store.values().stream().filter(t -> t.isRevoked()).findFirst().orElseThrow();
		assertThat(old.getReplacedById()).isNotNull();
		assertThat(store.values().stream().filter(t -> !t.isRevoked())).hasSize(1);
	}

	@Test
	void reuseInsideGraceReturnsTheNextTokenOfTheChain() {
		AuthResponse first = login();
		AuthResponse second = service.refresh(first.refreshToken(), "ip");
		clock.advance(Duration.ofSeconds(10));

		AuthResponse third = service.refresh(first.refreshToken(), "ip");

		assertThat(third.refreshToken()).isNotIn(first.refreshToken(), second.refreshToken());
		assertThat(store.values().stream().filter(t -> !t.isRevoked())).hasSize(1);
		verify(tokens, never()).revokeAllActive(any(), any());
	}

	@Test
	void reuseAfterGraceRevokesEverything() {
		AuthResponse first = login();
		service.refresh(first.refreshToken(), "ip");
		clock.advance(Duration.ofSeconds(61));

		assertThatThrownBy(() -> service.refresh(first.refreshToken(), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("SESSION_REVOKED"));
		verify(tokens).revokeAllActive(eq(rep.getId()), any(Instant.class));
		assertThat(store.values()).allMatch(RefreshToken::isRevoked);
	}

	@Test
	void reuseInsideGraceFailsWhenTheChainWasLoggedOut() {
		AuthResponse first = login();
		AuthResponse second = service.refresh(first.refreshToken(), "ip");
		service.logout(second.refreshToken());

		assertThatThrownBy(() -> service.refresh(first.refreshToken(), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("SESSION_EXPIRED"));
	}

	@Test
	void unknownLoggedOutAndExpiredTokensAreSessionExpired() {
		assertThatThrownBy(() -> service.refresh("nope", "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("SESSION_EXPIRED"));

		AuthResponse res = login();
		clock.advance(Duration.ofDays(31));
		assertThatThrownBy(() -> service.refresh(res.refreshToken(), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("SESSION_EXPIRED"));

		clock.set(T0);
		AuthResponse res2 = login();
		service.logout(res2.refreshToken());
		service.logout(res2.refreshToken()); // idempotent
		assertThatThrownBy(() -> service.refresh(res2.refreshToken(), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("SESSION_EXPIRED"));
	}

	@Test
	void refreshOfADeactivatedUserIsAccountDisabled() {
		AuthResponse res = login();
		rep.changeActive(false, T0);

		assertThatThrownBy(() -> service.refresh(res.refreshToken(), "ip"))
				.satisfies(e -> assertThat(code(e)).isEqualTo("ACCOUNT_DISABLED"));
	}

	@Test
	void changePasswordRulesAndSessionHandling() {
		when(currentUser.id()).thenReturn(rep.getId());

		assertThatThrownBy(() -> service.changePassword("wrong wrong wrong", "another long passphrase", null))
				.satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_CURRENT_PASSWORD"));
		assertThatThrownBy(() -> service.changePassword(PASSWORD, PASSWORD, null))
				.satisfies(e -> assertThat(((ApiException) e).details()).containsEntry("reason", "SAME_AS_CURRENT"));
		assertThatThrownBy(() -> service.changePassword(PASSWORD, "short", null))
				.satisfies(e -> assertThat(((ApiException) e).details()).containsEntry("reason", "LENGTH"));

		rep.setTemporaryPassword(rep.getPasswordHash(), T0.plusSeconds(100), T0);
		service.changePassword(PASSWORD, "another long passphrase", "current-refresh-token");

		assertThat(rep.isMustChangePassword()).isFalse();
		assertThat(rep.getTemporaryPasswordExpiresAt()).isNull();
		assertThat(rep.getPasswordChangedAt()).isEqualTo(T0);
		verify(tokens).revokeAllActiveExcept(eq(rep.getId()), eq(AuthService.hash("current-refresh-token")), any());
		verify(cache).evict(rep.getId());
	}
}
