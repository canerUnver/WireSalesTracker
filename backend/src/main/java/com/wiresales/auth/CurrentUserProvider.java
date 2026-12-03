package com.wiresales.auth;

import com.wiresales.common.ApiException;
import com.wiresales.user.Role;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * The one way services read the current user. Services call this, never the controller layer.
 *
 * <p>Scheduled jobs have no user: wrap them in {@link #runAsSystem(Runnable)}. Inside, {@link #isSystem()} is true,
 * {@link #actorIdOrNull()} is null (store {@code userId = null}; the app shows "System"), and every method that needs a
 * real user ({@link #get()}, {@link #id()}, ...) throws.
 */
@Component
public class CurrentUserProvider {

	/** Marker principal for the SYSTEM actor. */
	enum SystemActor {
		INSTANCE
	}

	/** The real user of this request, if any. Empty for jobs and for unauthenticated calls. */
	public Optional<CurrentUser> find() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth != null && auth.getPrincipal() instanceof CurrentUser user) {
			return Optional.of(user);
		}
		return Optional.empty();
	}

	public boolean isSystem() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		return auth != null && auth.getPrincipal() == SystemActor.INSTANCE;
	}

	/** The current user. Throws 401 when there is none (web) or IllegalStateException when called from a job. */
	public CurrentUser get() {
		if (isSystem()) {
			throw new IllegalStateException("This operation needs a real user but runs as the SYSTEM actor.");
		}
		return find().orElseThrow(ApiException::unauthenticated);
	}

	public UUID id() {
		return get().id();
	}

	public Role role() {
		return get().role();
	}

	public boolean isManager() {
		return get().isManager();
	}

	/** Throws 403 FORBIDDEN unless the current user is a MANAGER. */
	public void requireManager() {
		if (!get().isManager()) {
			throw ApiException.forbidden();
		}
	}

	/** Id for audit fields such as an activity's userId: the user's id, or null for the SYSTEM actor. */
	public UUID actorIdOrNull() {
		if (isSystem()) {
			return null;
		}
		return get().id();
	}

	public void runAsSystem(Runnable job) {
		callAsSystem(() -> {
			job.run();
			return null;
		});
	}

	public <T> T callAsSystem(Supplier<T> job) {
		SecurityContext previous = SecurityContextHolder.getContext();
		SecurityContext system = SecurityContextHolder.createEmptyContext();
		system.setAuthentication(new UsernamePasswordAuthenticationToken(SystemActor.INSTANCE, null, List.of()));
		SecurityContextHolder.setContext(system);
		try {
			return job.get();
		}
		finally {
			SecurityContextHolder.setContext(previous);
		}
	}
}
