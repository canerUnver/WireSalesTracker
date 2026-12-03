package com.wiresales.quote;

import com.wiresales.common.ApiException;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * The status transition table (v1 plus v1.1: Revise to SUPERSEDED and manager Reopen of WON/LOST to NEGOTIATING). Any
 * other transition is rejected with 409 INVALID_STATUS_TRANSITION.
 */
final class QuoteTransitions {

	private static final Map<QuoteStatus, Set<QuoteStatus>> ALLOWED = Map.of(
			QuoteStatus.DRAFT, Set.of(QuoteStatus.SENT, QuoteStatus.NOT_QUOTED),
			QuoteStatus.SENT, Set.of(QuoteStatus.NEGOTIATING, QuoteStatus.WON, QuoteStatus.LOST, QuoteStatus.EXPIRED,
					QuoteStatus.SUPERSEDED),
			QuoteStatus.NEGOTIATING, Set.of(QuoteStatus.WON, QuoteStatus.LOST, QuoteStatus.EXPIRED,
					QuoteStatus.SUPERSEDED),
			QuoteStatus.EXPIRED, Set.of(QuoteStatus.LOST, QuoteStatus.SUPERSEDED),
			QuoteStatus.WON, Set.of(QuoteStatus.NEGOTIATING),
			QuoteStatus.LOST, Set.of(QuoteStatus.NEGOTIATING));

	private QuoteTransitions() {
	}

	static boolean isAllowed(QuoteStatus from, QuoteStatus to) {
		return ALLOWED.getOrDefault(from, Set.of()).contains(to);
	}

	static void require(QuoteStatus from, QuoteStatus to) {
		if (!isAllowed(from, to)) {
			throw invalid(from, to, "Durumu " + from + " olan bir teklif " + to + " durumuna geçemez.");
		}
	}

	static ApiException invalid(QuoteStatus from, QuoteStatus to, String message) {
		return new ApiException(HttpStatus.CONFLICT, "INVALID_STATUS_TRANSITION", message,
				Map.of("from", from.name(), "to", to == null ? "" : to.name()));
	}
}
