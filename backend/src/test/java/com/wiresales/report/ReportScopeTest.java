package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.wiresales.auth.CurrentUser;
import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.user.Role;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ReportScopeTest {

	private final UUID me = UUID.randomUUID();
	private final UUID other = UUID.randomUUID();

	private ReportScope scopeFor(Role role) {
		CurrentUserProvider provider = mock(CurrentUserProvider.class);
		CurrentUser user = new CurrentUser(me, "Test", role, true, false);
		when(provider.get()).thenReturn(user);
		when(provider.id()).thenReturn(me);
		if (role != Role.MANAGER) {
			org.mockito.Mockito.doThrow(ApiException.forbidden()).when(provider).requireManager();
		}
		return new ReportScope(new OwnershipGuard(provider), provider);
	}

	@Test
	void aRepIsAlwaysLimitedToOwnQuotes() {
		ReportScope scope = scopeFor(Role.REP);
		assertThat(scope.ownerScope(null)).contains(me);
		assertThat(scope.ownerScope(me)).contains(me);
	}

	@Test
	void aRepAskingForAnotherOwnerGets403() {
		ReportScope scope = scopeFor(Role.REP);
		assertThatThrownBy(() -> scope.ownerScope(other)).isInstanceOfSatisfying(ApiException.class,
				e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
	}

	@Test
	void aManagerSeesAllOrFiltersByRep() {
		ReportScope scope = scopeFor(Role.MANAGER);
		assertThat(scope.ownerScope(null)).isEmpty();
		assertThat(scope.ownerScope(other)).contains(other);
		scope.requireManager();
	}

	@Test
	void requireManagerRejectsARep() {
		ReportScope scope = scopeFor(Role.REP);
		assertThatThrownBy(scope::requireManager).isInstanceOfSatisfying(ApiException.class,
				e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
	}
}
