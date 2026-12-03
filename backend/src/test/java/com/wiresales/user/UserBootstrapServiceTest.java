package com.wiresales.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.MutableClock;
import com.wiresales.auth.CurrentUserCache;
import com.wiresales.auth.LoginAttemptService;
import com.wiresales.auth.PasswordService;
import com.wiresales.auth.RefreshTokenRepository;
import com.wiresales.common.BusinessClock;
import com.wiresales.setting.AuthSettings;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class UserBootstrapServiceTest {

	private static final Instant T0 = Instant.parse("2026-11-09T09:00:00Z");

	private final UserRepository users = mock(UserRepository.class);
	private final RefreshTokenRepository tokens = mock(RefreshTokenRepository.class);
	private final CurrentUserCache cache = mock(CurrentUserCache.class);
	private final LoginAttemptService attempts = mock(LoginAttemptService.class);
	private final AuthSettings settings = mock(AuthSettings.class);
	private final PasswordService passwords = new PasswordService(new BCryptPasswordEncoder(4));
	private UserBootstrapService service;

	@BeforeEach
	void setUp() {
		when(settings.temporaryPasswordLifetime()).thenReturn(Duration.ofHours(72));
		service = new UserBootstrapService(users, tokens, passwords, cache, attempts, settings,
				new BusinessClock(new MutableClock(T0, BusinessClock.ZONE)));
	}

	@Test
	void createsOneManagerOnAnEmptyTable() {
		when(users.count()).thenReturn(0L);

		boolean created = service.bootstrapIfEmpty(" Admin@Example.com ", "Admin User", "copper wire roll 2026");

		assertThat(created).isTrue();
		ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
		verify(users).save(saved.capture());
		assertThat(saved.getValue().getEmail()).isEqualTo("admin@example.com");
		assertThat(saved.getValue().getRole()).isEqualTo(Role.MANAGER);
		assertThat(saved.getValue().isActive()).isTrue();
		assertThat(saved.getValue().isMustChangePassword()).isTrue();
		assertThat(saved.getValue().getPasswordHash()).startsWith("$2");
	}

	@Test
	void doesNothingWhenAnyUserExists() {
		when(users.count()).thenReturn(1L);

		assertThat(service.bootstrapIfEmpty("other@example.com", "Other Admin", "copper wire roll 2026")).isFalse();
		verify(users, never()).save(any());
	}

	@Test
	void missingVariablesOnlyWarn() {
		when(users.count()).thenReturn(0L);

		assertThat(service.bootstrapIfEmpty("", "", "")).isFalse();
		assertThat(service.bootstrapIfEmpty(null, null, null)).isFalse();
		verify(users, never()).save(any());
	}

	@Test
	void aWeakBootstrapPasswordFailsStartup() {
		when(users.count()).thenReturn(0L);

		assertThatThrownBy(() -> service.bootstrapIfEmpty("admin@example.com", "Admin User", "12345678"))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("bootstrap");
		verify(users, never()).save(any());
	}

	@Test
	void recoveryPromotesActivatesResetsAndRevokes() {
		AppUser rep = new AppUser("rep@example.com", "Rep One", Role.REP, passwords.hash("copper wire roll 2026"),
				null, T0);
		rep.changeActive(false, T0);
		ReflectionTestUtils.setField(rep, "id", UUID.randomUUID());
		when(users.findByEmail("rep@example.com")).thenReturn(Optional.of(rep));

		Optional<String> temporary = service.recoverManager(" REP@example.com ");

		assertThat(temporary).hasValueSatisfying(p -> assertThat(p).hasSize(12));
		assertThat(rep.getRole()).isEqualTo(Role.MANAGER);
		assertThat(rep.isActive()).isTrue();
		assertThat(rep.isMustChangePassword()).isTrue();
		assertThat(passwords.matches(temporary.get(), rep.getPasswordHash())).isTrue();
		verify(tokens).revokeAllActive(rep.getId(), T0);
		verify(attempts).clearEmail("rep@example.com");
		verify(cache).evict(rep.getId());
	}

	@Test
	void recoveryWithAnUnknownEmailChangesNothing() {
		when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

		assertThat(service.recoverManager("nobody@example.com")).isEmpty();
		verify(users, never()).saveAndFlush(any());
		verify(tokens, never()).revokeAllActive(any(), any());
	}

	@Test
	void devSeedCreatesOneManagerAndTwoRepsWithRandomPasswords() {
		when(users.existsByEmail(any())).thenReturn(false);

		var created = service.seedDevUsers();

		assertThat(created).hasSize(3);
		ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
		verify(users, org.mockito.Mockito.times(3)).save(saved.capture());
		assertThat(saved.getAllValues()).extracting(AppUser::getRole).containsExactly(Role.MANAGER, Role.REP, Role.REP);
	}
}
