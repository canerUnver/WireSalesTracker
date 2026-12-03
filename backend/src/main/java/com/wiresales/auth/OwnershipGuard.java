package com.wiresales.auth;

import com.wiresales.common.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

/**
 * Reusable rules for owned records (quotes now, customers later): a rep sees only their own records, a manager sees
 * all, only a manager changes an owner.
 *
 * <p>Usage in a feature repository/service:
 * <pre>
 * // list and count: filter inside the query, never load-then-check
 * repo.findAll(guard.&lt;Quote&gt;visibleTo("ownerId").and(otherFilters), pageable);
 * // by id: the same filter makes another rep's record behave exactly like a missing one
 * repo.findOne(guard.&lt;Quote&gt;visibleTo("ownerId").and(byId)).orElseThrow(ApiException::notFound);
 * // create: owner is always the caller; ignore any ownerId from the client
 * quote.setOwnerId(guard.ownerForNewRecord());
 * // change owner: manager only (403)
 * guard.requireCanChangeOwner();
 * </pre>
 */
@Component
public class OwnershipGuard {

	private final CurrentUserProvider currentUser;

	public OwnershipGuard(CurrentUserProvider currentUser) {
		this.currentUser = currentUser;
	}

	/** Empty for a manager (sees everything), the user's own id for a rep. For hand-written queries. */
	public Optional<UUID> visibleOwnerId() {
		CurrentUser user = currentUser.get();
		return user.isManager() ? Optional.empty() : Optional.of(user.id());
	}

	/** Query filter: no restriction for a manager, {@code ownerAttribute = currentUser} for a rep. */
	public <T> Specification<T> visibleTo(String ownerAttribute) {
		CurrentUser user = currentUser.get();
		if (user.isManager()) {
			return (root, query, cb) -> cb.conjunction();
		}
		return (root, query, cb) -> cb.equal(root.get(ownerAttribute), user.id());
	}

	/** Same check for a record already in memory (e.g. after a manager-only path). Prefer {@link #visibleTo}. */
	public boolean canSee(UUID ownerId) {
		CurrentUser user = currentUser.get();
		return user.isManager() || user.id().equals(ownerId);
	}

	/** The owner of a record created now: always the caller. Throws from a job (no real user). */
	public UUID ownerForNewRecord() {
		return currentUser.id();
	}

	/** Changing an owner is a manager-only action: 403 FORBIDDEN for a rep. */
	public void requireCanChangeOwner() {
		currentUser.requireManager();
	}

	/** 404 with the same body as a missing record. */
	public ApiException notFound() {
		return ApiException.notFound();
	}
}
