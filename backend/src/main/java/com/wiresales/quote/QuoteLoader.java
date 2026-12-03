package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

/**
 * Loads a quote the way the auth spec demands: ownership is part of the query, so another rep's quote behaves exactly
 * like a missing one (404 NOT_FOUND, same body).
 */
@Component
class QuoteLoader {

	private final QuoteRepository quotes;
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;

	QuoteLoader(QuoteRepository quotes, OwnershipGuard guard, CurrentUserProvider currentUser) {
		this.quotes = quotes;
		this.guard = guard;
		this.currentUser = currentUser;
	}

	/** A quote the current user may read: own for a rep, any for a manager. 404 otherwise. */
	Quote visible(UUID id) {
		Specification<Quote> byId = (root, query, cb) -> cb.equal(root.get("id"), id);
		return quotes.findOne(guard.<Quote>visibleTo("ownerId").and(byId)).orElseThrow(guard::notFound);
	}

	/**
	 * A quote the current user may change. Assumption: the spec's "Who: owner" means only the owner changes a quote,
	 * also for managers (they read all and reassign). A manager acting on someone else's quote gets 403 FORBIDDEN.
	 */
	Quote owned(UUID id) {
		Quote quote = visible(id);
		if (!quote.ownerId.equals(currentUser.id())) {
			throw ApiException.forbidden();
		}
		return quote;
	}
}
