package com.wiresales.user;

import java.util.UUID;

/**
 * Contract between user management and the quote tracker. Implemented by {@code quote.QuoteReassigner} (DRAFT, SENT
 * and NEGOTIATING quotes only).
 */
public interface OpenQuoteReassigner {

	/** Number of open quotes (DRAFT, SENT, NEGOTIATING) owned by the user. */
	int countOpen(UUID userId);

	/**
	 * Moves all open quotes from one user to another and writes one REASSIGN activity per quote. Runs inside the
	 * caller's transaction. Returns the number of quotes moved.
	 */
	int reassignOpen(UUID fromUserId, UUID toUserId, UUID actorUserId);
}
