package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.common.ApiException;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class QuoteTransitionsTest {

	private static final Set<String> ALLOWED = Set.of("DRAFT>SENT", "SENT>NEGOTIATING", "SENT>WON", "SENT>LOST",
			"SENT>EXPIRED", "NEGOTIATING>WON", "NEGOTIATING>LOST", "NEGOTIATING>EXPIRED", "EXPIRED>LOST", "SENT>SUPERSEDED",
			"NEGOTIATING>SUPERSEDED", "EXPIRED>SUPERSEDED", "WON>NEGOTIATING", "LOST>NEGOTIATING", "DRAFT>NOT_QUOTED");

	@Test
	void exactlyTheSpecTableIsAllowed() {
		for (QuoteStatus from : QuoteStatus.values()) {
			for (QuoteStatus to : QuoteStatus.values()) {
				assertThat(QuoteTransitions.isAllowed(from, to)).as(from + ">" + to)
						.isEqualTo(ALLOWED.contains(from + ">" + to));
			}
		}
	}

	@Test
	void anythingElseIsA409WithTheSpecCode() {
		assertThatThrownBy(() -> QuoteTransitions.require(QuoteStatus.WON, QuoteStatus.LOST))
				.isInstanceOfSatisfying(ApiException.class, e -> {
					assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
					assertThat(e.code()).isEqualTo("INVALID_STATUS_TRANSITION");
				});
		QuoteTransitions.require(QuoteStatus.DRAFT, QuoteStatus.SENT);
	}

	@Test
	void liveAndOpenStatuses() {
		assertThat(QuoteStatus.DRAFT.isOpen()).isTrue();
		assertThat(QuoteStatus.DRAFT.isLive()).isFalse();
		assertThat(QuoteStatus.NEGOTIATING.isLive()).isTrue();
		assertThat(QuoteStatus.EXPIRED.isOpen()).isFalse();
	}
}
