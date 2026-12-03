package com.wiresales.report;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Shared access rules of every report (reporting-overview.md, section 1). A rep is always limited to their own
 * quotes; a rep-sent {@code ownerId} of another user is 403 (not silently ignored). A manager sees all quotes and may
 * narrow to one rep. Manager-only reports call {@link #requireManager()} first.
 */
@Component
public class ReportScope {

	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;

	public ReportScope(OwnershipGuard guard, CurrentUserProvider currentUser) {
		this.guard = guard;
		this.currentUser = currentUser;
	}

	/**
	 * The owner the report must be restricted to: the rep's own id for a rep (403 if another id is requested), the
	 * requested id (or empty = everyone) for a manager.
	 */
	public Optional<UUID> ownerScope(UUID requestedOwnerId) {
		Optional<UUID> forced = guard.visibleOwnerId();
		if (forced.isPresent()) {
			if (requestedOwnerId != null && !requestedOwnerId.equals(forced.get())) {
				throw ApiException.forbidden();
			}
			return forced;
		}
		return Optional.ofNullable(requestedOwnerId);
	}

	/** For manager-only reports: 403 for a rep. */
	public void requireManager() {
		currentUser.requireManager();
	}
}
