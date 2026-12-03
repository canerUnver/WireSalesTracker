package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.auth.CurrentUserProvider;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** wonAt / missedAt on transitions, sourceQuoteId on duplicate, and the our-side lost reasons. */
class ReportingPrerequisitesIntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	QuoteExpiryService expiry;
	@Autowired
	CurrentUserProvider currentUser;

	@Test
	void acceptingSetsWonAtAndLeavesMissedAtEmpty() throws Exception {
		String c = customer(rep1Token, "Won Co", "DE");
		String id = sentQuote(rep1Token, c, "10", "900").get("id").asString();
		JsonNode won = followUp(rep1Token, id, followUp("ACCEPTED", null));
		assertThat(won.get("wonAt").asString()).isEqualTo("2026-11-09");
		assertThat(won.get("missedAt").isNull()).isTrue();
	}

	@Test
	void rejectingSetsMissedAt() throws Exception {
		String c = customer(rep1Token, "Lost Co", "DE");
		String id = sentQuote(rep1Token, c, "10", "900").get("id").asString();
		Map<String, Object> reject = followUp("REJECTED", null);
		reject.put("lostReason", "PRICE_WITHDRAWN_OUR_SIDE");
		JsonNode lost = followUp(rep1Token, id, reject);
		assertThat(lost.get("missedAt").asString()).isEqualTo("2026-11-09");
		assertThat(lost.get("lostReason").asString()).isEqualTo("PRICE_WITHDRAWN_OUR_SIDE");
		assertThat(lost.get("wonAt").isNull()).isTrue();
	}

	@Test
	void anExpiredQuoteLaterClosedAsLostKeepsItsExpiredDate() throws Exception {
		String c = customer(rep1Token, "Exp Co", "DE");
		String id = sentQuote(rep1Token, c, "10", "900").get("id").asString(); // valid until 11-16
		advanceDays(8); // 11-17
		currentUser.runAsSystem(expiry::expireOverdue);
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("missedAt").asString())
				.isEqualTo("2026-11-17");
		advanceDays(3);
		JsonNode lost = api(200, "POST", "/api/quotes/" + id + "/close-lost", Map.of("lostReason", "CAPACITY_DECLINED"),
				rep1Token);
		assertThat(lost.get("status").asString()).isEqualTo("LOST");
		assertThat(lost.get("missedAt").asString()).isEqualTo("2026-11-17");
	}

	@Test
	void duplicateLinksBackToTheSourceQuote() throws Exception {
		String c = customer(rep1Token, "Dup Co", "DE");
		String id = sentQuote(rep1Token, c, "10", "900").get("id").asString();
		JsonNode copy = api(201, "POST", "/api/quotes/" + id + "/duplicate", null, rep1Token);
		assertThat(copy.get("sourceQuoteId").asString()).isEqualTo(id);
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("sourceQuoteId").isNull()).isTrue();
	}
}
