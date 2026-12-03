package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.common.ApiException;
import com.wiresales.user.Role;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class CurrentUserProviderTest {

	private final CurrentUserProvider provider = new CurrentUserProvider();
	private final OwnershipGuard guard = new OwnershipGuard(provider);

	@AfterEach
	void clear() {
		SecurityContextHolder.clearContext();
	}

	private CurrentUser login(Role role) {
		CurrentUser user = new CurrentUser(UUID.randomUUID(), "Test User", role, true, false);
		SecurityContextHolder.getContext()
				.setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
		return user;
	}

	@Test
	void exposesIdRoleAndManagerChecks() {
		CurrentUser rep = login(Role.REP);

		assertThat(provider.id()).isEqualTo(rep.id());
		assertThat(provider.role()).isEqualTo(Role.REP);
		assertThat(provider.isManager()).isFalse();
		assertThatThrownBy(provider::requireManager)
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FORBIDDEN"));

		login(Role.MANAGER);
		assertThat(provider.isManager()).isTrue();
		provider.requireManager();
	}

	@Test
	void withoutAUserWebCodeGets401() {
		assertThatThrownBy(provider::get)
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("UNAUTHENTICATED"));
	}

	@Test
	void jobsRunAsTheSystemActorAndCannotUseUserOnlyCalls() {
		login(Role.MANAGER);

		provider.runAsSystem(() -> {
			assertThat(provider.isSystem()).isTrue();
			assertThat(provider.actorIdOrNull()).isNull();
			assertThatThrownBy(provider::id).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(guard::ownerForNewRecord).isInstanceOf(IllegalStateException.class);
		});

		// The previous user is restored afterwards.
		assertThat(provider.isSystem()).isFalse();
		assertThat(provider.actorIdOrNull()).isNotNull();
	}

	@Test
	void guardFiltersRepsByOwnerAndLeavesManagersUnrestricted() {
		CurrentUser rep = login(Role.REP);
		assertThat(guard.visibleOwnerId()).contains(rep.id());
		assertThat(guard.canSee(rep.id())).isTrue();
		assertThat(guard.canSee(UUID.randomUUID())).isFalse();
		assertThat(guard.ownerForNewRecord()).isEqualTo(rep.id());
		assertThatThrownBy(guard::requireCanChangeOwner)
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("FORBIDDEN"));
		assertThat(guard.notFound().code()).isEqualTo("NOT_FOUND");

		@SuppressWarnings("unchecked")
		Root<Object> root = Mockito.mock(Root.class);
		@SuppressWarnings("unchecked")
		Path<Object> ownerPath = Mockito.mock(Path.class);
		CriteriaBuilder cb = Mockito.mock(CriteriaBuilder.class);
		Predicate equalTo = Mockito.mock(Predicate.class);
		Mockito.when(root.get("ownerId")).thenReturn(ownerPath);
		Mockito.when(cb.equal(ownerPath, rep.id())).thenReturn(equalTo);
		assertThat(guard.<Object>visibleTo("ownerId").toPredicate(root, null, cb)).isSameAs(equalTo);

		login(Role.MANAGER);
		Predicate all = Mockito.mock(Predicate.class);
		Mockito.when(cb.conjunction()).thenReturn(all);
		assertThat(guard.visibleOwnerId()).isEmpty();
		assertThat(guard.canSee(UUID.randomUUID())).isTrue();
		assertThat(guard.<Object>visibleTo("ownerId").toPredicate(root, null, cb)).isSameAs(all);
		guard.requireCanChangeOwner();
	}
}
