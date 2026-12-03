package com.wiresales.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.MutableClock;
import com.wiresales.auth.CurrentUser;
import com.wiresales.auth.CurrentUserCache;
import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.LoginAttemptService;
import com.wiresales.auth.PasswordService;
import com.wiresales.auth.RefreshTokenRepository;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.setting.AuthSettings;
import com.wiresales.user.UserDtos.CreateUserRequest;
import com.wiresales.user.UserDtos.UpdateUserRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class UserServiceTest {

	private static final Instant T0 = Instant.parse("2026-11-09T09:00:00Z");

	private final UserRepository users = mock(UserRepository.class);
	private final RefreshTokenRepository tokens = mock(RefreshTokenRepository.class);
	private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
	private final CurrentUserCache cache = mock(CurrentUserCache.class);
	private final LoginAttemptService attempts = mock(LoginAttemptService.class);
	private final OpenQuoteReassigner reassigner = mock(OpenQuoteReassigner.class);
	private final AuthSettings settings = mock(AuthSettings.class);
	private final PasswordService passwords = new PasswordService(new BCryptPasswordEncoder(4));
	private UserService service;
	private AppUser boss;
	private AppUser rep;
	private AppUser rep2;

	private AppUser user(String email, String name, Role role) {
		AppUser u = new AppUser(email, name, role, passwords.hash("copper wire roll 2026"), null, T0);
		ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
		when(users.findById(u.getId())).thenReturn(Optional.of(u));
		when(users.saveAndFlush(u)).thenReturn(u);
		return u;
	}

	@BeforeEach
	void setUp() {
		when(settings.temporaryPasswordLifetime()).thenReturn(Duration.ofHours(72));
		boss = user("boss@example.com", "The Boss", Role.MANAGER);
		rep = user("rep@example.com", "Rep One", Role.REP);
		rep2 = user("rep2@example.com", "Rep Two", Role.REP);
		actAs(boss);
		when(users.countByRoleAndActiveTrue(Role.MANAGER)).thenReturn(2L);
		service = new UserService(users, tokens, passwords, currentUser, cache, attempts, reassigner, settings,
				new BusinessClock(new MutableClock(T0, BusinessClock.ZONE)));
	}

	private void actAs(AppUser u) {
		CurrentUser cu = new CurrentUser(u.getId(), u.getFullName(), u.getRole(), u.isActive(), false);
		when(currentUser.get()).thenReturn(cu);
		when(currentUser.id()).thenReturn(u.getId());
		if (u.getRole() == Role.MANAGER) {
			org.mockito.Mockito.doNothing().when(currentUser).requireManager();
		}
		else {
			doThrow(ApiException.forbidden()).when(currentUser).requireManager();
		}
	}

	private static String code(Throwable t) {
		return ((ApiException) t).code();
	}

	@Test
	void everyManagementActionIsForbiddenForReps() {
		actAs(rep);
		UpdateUserRequest patch = new UpdateUserRequest("New Name", null, null, null, null);
		List<Runnable> actions = List.of(
				() -> service.list(null, null),
				() -> service.create(new CreateUserRequest("x@y.z", "Xy", Role.REP)),
				() -> service.update(rep2.getId(), patch),
				() -> service.resetPassword(rep2.getId()),
				() -> service.openQuoteCount(rep2.getId()));
		for (Runnable action : actions) {
			assertThatThrownBy(action::run).satisfies(e -> assertThat(code(e)).isEqualTo("FORBIDDEN"));
		}
		verify(users, never()).saveAndFlush(any());
	}

	@Test
	void createNormalizesStoresOnlyAHashAndReturnsTheTemporaryPassword() {
		when(users.existsByEmail("new@example.com")).thenReturn(false);
		when(users.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> inv.getArgument(0));

		var result = service.create(new CreateUserRequest(" New@Example.com ", " New Rep ", Role.REP));

		assertThat(result.temporaryPassword()).hasSize(12);
		assertThat(result.user().email()).isEqualTo("new@example.com");
		assertThat(result.user().fullName()).isEqualTo("New Rep");
		assertThat(result.user().mustChangePassword()).isTrue();
		org.mockito.ArgumentCaptor<AppUser> saved = org.mockito.ArgumentCaptor.forClass(AppUser.class);
		verify(users).saveAndFlush(saved.capture());
		assertThat(saved.getValue().getPasswordHash()).startsWith("$2").doesNotContain(result.temporaryPassword());
		assertThat(saved.getValue().getTemporaryPasswordExpiresAt()).isEqualTo(T0.plus(Duration.ofHours(72)));
		assertThat(saved.getValue().getCreatedBy()).isEqualTo(boss.getId());
	}

	@Test
	void createRejectsDuplicateEmailAndBadName() {
		when(users.existsByEmail("rep@example.com")).thenReturn(true);

		assertThatThrownBy(() -> service.create(new CreateUserRequest("REP@example.com", "Another", Role.REP)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("EMAIL_TAKEN"));
		assertThatThrownBy(() -> service.create(new CreateUserRequest("ok@example.com", " A ", Role.REP)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("VALIDATION_ERROR"));
		assertThatThrownBy(() -> service.create(new CreateUserRequest("ok@example.com", "x".repeat(121), Role.REP)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("VALIDATION_ERROR"));
	}

	@Test
	void managerCannotDeactivateOrDemoteSelfEvenAsTheLastManager() {
		when(users.countByRoleAndActiveTrue(Role.MANAGER)).thenReturn(1L);

		assertThatThrownBy(() -> service.update(boss.getId(), new UpdateUserRequest(null, null, null, false, null)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("CANNOT_CHANGE_SELF"));
		assertThatThrownBy(() -> service.update(boss.getId(), new UpdateUserRequest(null, null, Role.REP, null, null)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("CANNOT_CHANGE_SELF"));
		assertThatThrownBy(() -> service.resetPassword(boss.getId()))
				.satisfies(e -> assertThat(code(e)).isEqualTo("CANNOT_CHANGE_SELF"));
	}

	@Test
	void changesThatWouldLeaveNoActiveManagerAreRejected() {
		// The acting user is a different manager who somehow is not counted (e.g. a concurrent change).
		AppUser other = user("other@example.com", "Other Boss", Role.MANAGER);
		when(users.countByRoleAndActiveTrue(Role.MANAGER)).thenReturn(1L);

		assertThatThrownBy(() -> service.update(other.getId(), new UpdateUserRequest(null, null, Role.REP, null, null)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("LAST_MANAGER"));
		assertThatThrownBy(() -> service.update(other.getId(), new UpdateUserRequest(null, null, null, false, null)))
				.satisfies(e -> assertThat(code(e)).isEqualTo("LAST_MANAGER"));
		assertThat(other.getRole()).isEqualTo(Role.MANAGER);
		assertThat(other.isActive()).isTrue();
	}

	@Test
	void deactivationRevokesTokensEvictsTheCacheAndReassignsInTheSameCall() {
		when(reassigner.reassignOpen(rep.getId(), rep2.getId(), boss.getId())).thenReturn(3);

		var result = service.update(rep.getId(), new UpdateUserRequest(null, null, null, false, rep2.getId()));

		assertThat(result.reassignedQuoteCount()).isEqualTo(3);
		assertThat(result.user().active()).isFalse();
		InOrder order = inOrder(reassigner, users, cache, tokens);
		order.verify(reassigner).reassignOpen(rep.getId(), rep2.getId(), boss.getId());
		order.verify(users).saveAndFlush(rep);
		order.verify(cache).evict(rep.getId());
		order.verify(tokens).revokeAllActive(rep.getId(), T0);
	}

	@Test
	void aFailingReassignAbortsBeforeAnythingIsSaved() {
		when(reassigner.reassignOpen(any(), any(), any())).thenThrow(new IllegalStateException("boom"));

		assertThatThrownBy(() -> service.update(rep.getId(), new UpdateUserRequest(null, null, null, false, rep2.getId())))
				.isInstanceOf(IllegalStateException.class);
		verify(users, never()).saveAndFlush(any());
		verify(tokens, never()).revokeAllActive(any(), any());
	}

	@Test
	void invalidReassignTargetsAreRejectedAndTheUserStaysActive() {
		AppUser inactive = user("off@example.com", "Off Rep", Role.REP);
		inactive.changeActive(false, T0);

		for (UUID target : List.of(inactive.getId(), rep.getId(), UUID.randomUUID())) {
			assertThatThrownBy(() -> service.update(rep.getId(), new UpdateUserRequest(null, null, null, false, target)))
					.satisfies(e -> assertThat(code(e)).isEqualTo("INVALID_REASSIGN_TARGET"));
		}
		assertThat(rep.isActive()).isTrue();
		verify(reassigner, never()).reassignOpen(any(), any(), any());
	}

	@Test
	void reassignTargetIsIgnoredWhenNotDeactivating() {
		service.update(rep.getId(), new UpdateUserRequest("Renamed Rep", null, null, null, rep2.getId()));

		verify(reassigner, never()).reassignOpen(any(), any(), any());
		assertThat(rep.getFullName()).isEqualTo("Renamed Rep");
		verify(tokens, never()).revokeAllActive(any(), any());
	}

	@Test
	void resetPasswordSetsATemporaryPasswordRevokesSessionsAndClearsTheLock() {
		var result = service.resetPassword(rep.getId());

		assertThat(result.temporaryPassword()).hasSize(12);
		assertThat(rep.isMustChangePassword()).isTrue();
		assertThat(rep.getTemporaryPasswordExpiresAt()).isEqualTo(T0.plus(Duration.ofHours(72)));
		assertThat(passwords.matches(result.temporaryPassword(), rep.getPasswordHash())).isTrue();
		verify(attempts).clearEmail("rep@example.com");
		verify(tokens).revokeAllActive(rep.getId(), T0);
		verify(cache).evict(rep.getId());
	}

	@Test
	void optionsAreSortedInTurkishOrderAndHideInactiveByDefault() {
		AppUser can = user("can@example.com", "Can", Role.REP);
		AppUser caglar = user("c@example.com", "Çağlar", Role.REP);
		AppUser deniz = user("d@example.com", "Deniz", Role.REP);
		AppUser gone = user("g@example.com", "Aaa Gone", Role.REP);
		gone.changeActive(false, T0);
		when(users.findAll()).thenReturn(List.of(deniz, caglar, gone, can));

		assertThat(service.options(false)).extracting(UserDtos.UserOption::fullName)
				.containsExactly("Can", "Çağlar", "Deniz");
		assertThat(service.options(true)).extracting(UserDtos.UserOption::fullName)
				.containsExactly("Aaa Gone", "Can", "Çağlar", "Deniz");
		assertThat(service.options(true).get(0).active()).isFalse();
	}

	@Test
	void openQuoteCountComesFromTheReassigner() {
		when(reassigner.countOpen(rep.getId())).thenReturn(4);
		assertThat(service.openQuoteCount(rep.getId()).count()).isEqualTo(4);
		assertThatThrownBy(() -> service.openQuoteCount(UUID.randomUUID()))
				.satisfies(e -> assertThat(code(e)).isEqualTo("NOT_FOUND"));
	}
}
