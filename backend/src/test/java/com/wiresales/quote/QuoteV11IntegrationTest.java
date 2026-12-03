package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.auth.CurrentUserProvider;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Tracker v1.1: revisions, related quote, final agreed price, manager reopen, Team filters and the manager summary. */
class QuoteV11IntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	QuoteExpiryService expiry;
	@Autowired
	CurrentUserProvider currentUser;

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	/** A revision body: a full quote (same shape as a draft) with a new TON price. */
	private Map<String, Object> reviseBody(String customerId, String price) {
		return new LinkedHashMap<>(draft(customerId, line("TON", "10", price, null)));
	}

	// ---------------------------------------------------------------- revisions

	@Test
	void reviseCreatesTheNextRevisionAndSupersedesThePreviousOne() throws Exception {
		String customerId = customer(rep1Token, "Revise Co", "DE");
		JsonNode r1 = sentQuote(rep1Token, customerId, "10", "900");
		String r1Id = r1.get("id").asString();

		JsonNode r2 = api(201, "POST", "/api/quotes/" + r1Id + "/revise", reviseBody(customerId, "850"), rep1Token);
		assertThat(r2.get("quoteNo").asString()).isEqualTo(r1.get("quoteNo").asString());
		assertThat(r2.get("revisionNo").asInt()).isEqualTo(2);
		assertThat(r2.get("status").asString()).isEqualTo("SENT");
		assertThat(r2.get("quoteTotal").asString()).isEqualTo("8500.00");
		assertThat(r2.get("sourceQuoteId").isNull()).isTrue();
		assertThat(r2.get("validUntil").asString()).isEqualTo("2026-11-16");
		assertThat(r2.get("revisions")).hasSize(2);
		assertThat(r2.get("activities").get(0).get("type").asString()).isEqualTo("REVISION");

		JsonNode old = api(200, "GET", "/api/quotes/" + r1Id, null, rep1Token);
		assertThat(old.get("status").asString()).isEqualTo("SUPERSEDED");
		assertThat(old.get("nextFollowUpDate").isNull()).isTrue();
		List<String> types = old.get("activities").valueStream().map(a -> a.get("type").asString()).toList();
		assertThat(types).contains("STATUS_CHANGE", "REVISION");

		// Out of every list.
		assertThat(ids(api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items")))
				.containsExactly(r2.get("id").asString());
		assertThat(ids(api(200, "GET", "/api/quotes/team", null, managerToken).get("items")))
				.containsExactly(r2.get("id").asString());
		// A superseded revision cannot be revised again.
		assertThat(code(api(409, "POST", "/api/quotes/" + r1Id + "/revise", reviseBody(customerId, "800"), rep1Token)))
				.isEqualTo("INVALID_STATUS_TRANSITION");
	}

	@Test
	void reviseNeedsACompleteQuoteDraftsCannotBeRevisedAndOtherRepsGetA404() throws Exception {
		String customerId = customer(rep1Token, "Guard Co", "DE");
		String draftId = createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null))).get("id").asString();
		assertThat(code(api(409, "POST", "/api/quotes/" + draftId + "/revise", reviseBody(customerId, "850"), rep1Token)))
				.isEqualTo("INVALID_STATUS_TRANSITION");

		String sentId = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		api(404, "POST", "/api/quotes/" + sentId + "/revise", reviseBody(customerId, "850"), rep2Token);
		// No payment terms: the same 400 as "Mark as sent".
		Map<String, Object> incomplete = reviseBody(customerId, "850");
		incomplete.remove("advancePercent");
		assertThat(code(api(400, "POST", "/api/quotes/" + sentId + "/revise", incomplete, rep1Token)))
				.isEqualTo("VALIDATION_ERROR");
		assertThat(api(200, "GET", "/api/quotes/" + sentId, null, rep1Token).get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void theManagerCanReviseARepsQuoteAndTheRepStaysTheOwner() throws Exception {
		String customerId = customer(rep1Token, "Mgr Revise Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		JsonNode r2 = api(201, "POST", "/api/quotes/" + id + "/revise", reviseBody(customerId, "880"), managerToken);
		assertThat(r2.get("owner").get("id").asString()).isEqualTo(rep1.getId().toString());
		assertThat(r2.get("activities").get(0).get("userId").asString()).isEqualTo(manager.getId().toString());
	}

	@Test
	void anExpiredQuoteCanBeRevisedForThirtyDaysAfterValidUntil() throws Exception {
		String customerId = customer(rep1Token, "Late Co", "DE");
		String within = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		String tooLate = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		jdbc.update("update quote set status = 'EXPIRED', valid_until = ? where id = ?::uuid", TODAY.minusDays(30), within);
		jdbc.update("update quote set status = 'EXPIRED', valid_until = ? where id = ?::uuid", TODAY.minusDays(31), tooLate);

		JsonNode r2 = api(201, "POST", "/api/quotes/" + within + "/revise", reviseBody(customerId, "800"), rep1Token);
		assertThat(r2.get("status").asString()).isEqualTo("SENT");
		assertThat(code(api(409, "POST", "/api/quotes/" + tooLate + "/revise", reviseBody(customerId, "800"), rep1Token)))
				.isEqualTo("INVALID_STATUS_TRANSITION");
	}

	// ---------------------------------------------------------------- related quote

	@Test
	void relatedQuoteMustBeAnotherQuoteOfTheSameCustomerAndLinksBothWays() throws Exception {
		String acme = customer(rep1Token, "Acme Related", "DE");
		String other = customer(rep1Token, "Other Related", "FR");
		JsonNode old = sentQuote(rep1Token, acme, "10", "900");
		String oldNo = old.get("quoteNo").asString();

		Map<String, Object> ok = draftWith(acme, "relatedQuoteNo", oldNo, line("TON", "5", "900", null));
		JsonNode created = createDraft(rep1Token, ok);
		assertThat(created.get("relatedQuoteNo").asString()).isEqualTo(oldNo);
		assertThat(created.get("relatedTo").get("id").asString()).isEqualTo(old.get("id").asString());

		JsonNode oldAgain = api(200, "GET", "/api/quotes/" + old.get("id").asString(), null, rep1Token);
		assertThat(oldAgain.get("relatedBy")).hasSize(1);
		assertThat(oldAgain.get("relatedBy").get(0).get("id").asString()).isEqualTo(created.get("id").asString());
		assertThat(oldAgain.get("status").asString()).isEqualTo("SENT"); // informational only

		// Another customer, an unknown number and another rep's quote number are all 400.
		for (String bad : List.of(oldNo, "Q-2026-99999")) {
			String customerId = bad.equals(oldNo) ? other : acme;
			JsonNode error = api(400, "POST", "/api/quotes",
					draftWith(customerId, "relatedQuoteNo", bad, line("TON", "5", "900", null)), rep1Token);
			assertThat(error.get("details").get("fields").has("relatedQuoteNo")).isTrue();
		}
		String rep2Customer = customer(rep2Token, "Rep2 Related", "DE");
		String rep2No = sentQuote(rep2Token, rep2Customer, "10", "900").get("quoteNo").asString();
		api(400, "POST", "/api/quotes", draftWith(acme, "relatedQuoteNo", rep2No, line("TON", "5", "900", null)), rep1Token);

		// Update: set, and a quote cannot relate to itself.
		String id = created.get("id").asString();
		api(400, "PUT", "/api/quotes/" + id, draftWith(acme, "relatedQuoteNo", created.get("quoteNo").asString(),
				line("TON", "5", "900", null)), rep1Token);
	}

	@Test
	void duplicateSetsTheRelatedQuoteNumberToTheSource() throws Exception {
		String customerId = customer(rep1Token, "Dup Related", "DE");
		JsonNode source = sentQuote(rep1Token, customerId, "10", "900");
		JsonNode copy = api(201, "POST", "/api/quotes/" + source.get("id").asString() + "/duplicate", null, rep1Token);
		assertThat(copy.get("relatedQuoteNo").asString()).isEqualTo(source.get("quoteNo").asString());
	}

	// ---------------------------------------------------------------- final agreed price

	@Test
	void wonValueUsesTheFinalAgreedPriceWhenGiven() throws Exception {
		String customerId = customer(rep1Token, "Final Price Co", "DE");
		String id = createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null), line("TON", "20", "1000", null)))
				.get("id").asString();
		JsonNode sent = send(rep1Token, id, Map.of());
		String line1 = sent.get("lines").get(0).get("id").asString();
		String line2 = sent.get("lines").get(1).get("id").asString();

		Map<String, Object> bad = followUp("ACCEPTED", null);
		bad.put("finalUnitPrices", List.of(Map.of("quoteLineId", line1, "finalUnitPrice", "0")));
		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/follow-ups", bad, rep1Token))).isEqualTo("VALIDATION_ERROR");
		Map<String, Object> notAccepted = followUp("NO_RESPONSE", "2026-11-13");
		notAccepted.put("finalUnitPrices", List.of(Map.of("quoteLineId", line1, "finalUnitPrice", "850")));
		api(400, "POST", "/api/quotes/" + id + "/follow-ups", notAccepted, rep1Token);

		Map<String, Object> accepted = followUp("ACCEPTED", null);
		accepted.put("wonQuantities", List.of(Map.of("quoteLineId", line2, "wonQuantity", "15")));
		accepted.put("finalUnitPrices", List.of(Map.of("quoteLineId", line1, "finalUnitPrice", "850"),
				Map.of("quoteLineId", line2, "finalUnitPrice", "950.50")));
		JsonNode won = followUp(rep1Token, id, accepted);
		// 10 x 850 + 15 x 950.50 = 8500 + 14257.50
		assertThat(won.get("wonTotal").asString()).isEqualTo("22757.50");
		assertThat(won.get("quoteTotal").asString()).isEqualTo("29000.00");
		assertThat(won.get("lines").get(0).get("finalUnitPrice").asString()).isEqualTo("850.00");
		assertThat(won.get("lines").get(0).get("unitPrice").asString()).isEqualTo("900.00");
		assertThat(won.get("lines").get(1).get("wonValue").asString()).isEqualTo("14257.50");
	}

	// ---------------------------------------------------------------- reopen

	@Test
	void onlyTheManagerReopensAndOnlyWithANote() throws Exception {
		String customerId = customer(rep1Token, "Reopen Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		Map<String, Object> reject = followUp("REJECTED", null);
		reject.put("lostReason", "PRICE");
		reject.put("competitorOrigin", "CN");
		followUp(rep1Token, id, reject);

		api(403, "POST", "/api/quotes/" + id + "/reopen", Map.of("note", "Customer came back"), rep1Token);
		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/reopen", Map.of(), managerToken))).isEqualTo("VALIDATION_ERROR");
		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/reopen", Map.of("note", "  "), managerToken)))
				.isEqualTo("VALIDATION_ERROR");

		jdbc.update("update quote set valid_until = ? where id = ?::uuid", TODAY.minusDays(1), id);
		JsonNode reopened = api(200, "POST", "/api/quotes/" + id + "/reopen", Map.of("note", "Customer came back"), managerToken);
		assertThat(reopened.get("status").asString()).isEqualTo("NEGOTIATING");
		assertThat(reopened.get("lostReason").isNull()).isTrue();
		assertThat(reopened.get("competitorOrigin").isNull()).isTrue();
		assertThat(reopened.get("missedAt").isNull()).isTrue();
		assertThat(reopened.get("validUntil").asString()).isEqualTo("2026-11-16"); // today + 7
		assertThat(reopened.get("nextFollowUpDate").asString()).isEqualTo("2026-11-12"); // today + 3 business days
		JsonNode last = reopened.get("activities").get(reopened.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("STATUS_CHANGE");
		assertThat(last.get("fromStatus").asString()).isEqualTo("LOST");
		assertThat(last.get("note").asString()).isEqualTo("Customer came back");

		// A reopened quote is live again: it shows in the owner's lists and can be won.
		assertThat(ids(api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items"))).contains(id);
		// Not WON/LOST any more: a second reopen is a 409.
		api(409, "POST", "/api/quotes/" + id + "/reopen", Map.of("note", "again"), managerToken);
	}

	@Test
	void reopeningAWonQuoteClearsTheWinAndKeepsAValidityThatIsStillOpen() throws Exception {
		String customerId = customer(rep1Token, "Reopen Won Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, id, followUp("ACCEPTED", null));
		assertThat(jdbc.queryForObject("select won_at from quote where id = ?::uuid", java.sql.Date.class, id)).isNotNull();

		JsonNode reopened = api(200, "POST", "/api/quotes/" + id + "/reopen", Map.of("note", "Order cancelled by buyer"),
				managerToken);
		assertThat(reopened.get("status").asString()).isEqualTo("NEGOTIATING");
		assertThat(reopened.get("wonTotal").isNull()).isTrue();
		assertThat(reopened.get("wonAt").isNull()).isTrue();
		assertThat(reopened.get("lines").get(0).get("wonValue").isNull()).isTrue();
		assertThat(reopened.get("validUntil").asString()).isEqualTo("2026-11-16"); // unchanged: still in the future

		Map<String, Object> withDate = Map.of("note", "x", "validUntil", "2026-11-20");
		followUp(rep1Token, id, followUp("ACCEPTED", null));
		assertThat(api(200, "POST", "/api/quotes/" + id + "/reopen", withDate, managerToken).get("validUntil").asString())
				.isEqualTo("2026-11-20");
		api(409, "POST", "/api/quotes/" + sentQuote(rep1Token, customerId, "5", "900").get("id").asString() + "/reopen",
				Map.of("note", "x"), managerToken);
	}

	// ---------------------------------------------------------------- team filters and summary

	@Test
	void teamQuotesFilterByCustomerCountryAndSentRange() throws Exception {
		String de = customer(rep1Token, "Team DE", "DE");
		String fr = customer(rep2Token, "Team FR", "FR");
		String a = sentQuote(rep1Token, de, "10", "900").get("id").asString();
		String b = sentQuote(rep2Token, fr, "10", "900").get("id").asString();
		String c = sentQuote(rep1Token, de, "10", "900").get("id").asString();
		jdbc.update("update quote set sent_at = ? where id = ?::uuid", TODAY.minusDays(5), c);

		assertThat(ids(api(200, "GET", "/api/quotes/team?countryCode=DE", null, managerToken).get("items")))
				.containsExactlyInAnyOrder(a, c);
		assertThat(api(200, "GET", "/api/quotes/team?countryCode=fr", null, managerToken).get("totalItems").asInt()).isEqualTo(1);
		assertThat(ids(api(200, "GET", "/api/quotes/team?sentFrom=2026-11-08", null, managerToken).get("items")))
				.containsExactlyInAnyOrder(a, b);
		assertThat(ids(api(200, "GET", "/api/quotes/team?sentTo=2026-11-08", null, managerToken).get("items")))
				.containsExactly(c);
		assertThat(ids(api(200, "GET", "/api/quotes/team?countryCode=DE&sentFrom=2026-11-09&sentTo=2026-11-09", null,
				managerToken).get("items"))).containsExactly(a);
		api(400, "GET", "/api/quotes/team?sentFrom=2026-11-09&sentTo=2026-11-01", null, managerToken);
		api(403, "GET", "/api/quotes/team?countryCode=DE", null, rep1Token);
	}

	@Test
	void summaryPerRepWithWinRateTonsAndReasons() throws Exception {
		String de = customer(rep1Token, "Sum DE", "DE");
		String fr = customer(rep2Token, "Sum FR", "FR");
		// rep1: one full win (10 t USD 9000), one partial win (6 of 10 t, USD 6000), one loss (PRICE/CN), one open.
		String w1 = sentQuote(rep1Token, de, "10", "900").get("id").asString();
		followUp(rep1Token, w1, followUp("ACCEPTED", null));
		JsonNode w2 = sentQuote(rep1Token, de, "10", "1000");
		Map<String, Object> partial = followUp("ACCEPTED", null);
		partial.put("wonQuantities", List.of(Map.of("quoteLineId", w2.get("lines").get(0).get("id").asString(),
				"wonQuantity", "6")));
		followUp(rep1Token, w2.get("id").asString(), partial);
		String l1 = sentQuote(rep1Token, de, "10", "900").get("id").asString();
		Map<String, Object> reject = followUp("REJECTED", null);
		reject.put("lostReason", "PRICE");
		reject.put("competitorOrigin", "CN");
		followUp(rep1Token, l1, reject);
		sentQuote(rep1Token, de, "10", "900");
		// rep2: one quote with unknown tons that expires, an old quote outside the range.
		String roll = createDraft(rep2Token, draft(fr, line("ROLL", "100", "10", null))).get("id").asString();
		String expired = send(rep2Token, roll, Map.of()).get("id").asString();
		jdbc.update("update quote set status = 'EXPIRED' where id = ?::uuid", expired);
		String old = sentQuote(rep2Token, fr, "10", "900").get("id").asString();
		jdbc.update("update quote set sent_at = ? where id = ?::uuid", TODAY.minusDays(40), old);

		JsonNode s = api(200, "GET", "/api/quotes/summary?from=2026-11-01&to=2026-11-30", null, managerToken);
		JsonNode overall = s.get("overall");
		assertThat(overall.get("countByStatus").get("WON").asInt()).isEqualTo(2);
		assertThat(overall.get("countByStatus").get("EXPIRED").asInt()).isEqualTo(1);
		assertThat(overall.get("winRate").asString()).isEqualTo("0.5000"); // 2 won / (2 won + 1 lost + 1 expired)

		JsonNode r1 = null;
		JsonNode r2 = null;
		for (JsonNode r : s.get("reps")) {
			if (r.get("repId").asString().equals(rep1.getId().toString())) {
				r1 = r;
			}
			else if (r.get("repId").asString().equals(rep2.getId().toString())) {
				r2 = r;
			}
		}
		assertThat(r1.get("quotedTons").get("tons").asString()).isEqualTo("40.000");
		assertThat(r1.get("quotedTons").get("incomplete").asBoolean()).isFalse();
		assertThat(r1.get("wonTons").get("tons").asString()).isEqualTo("16.000");
		assertThat(r1.get("wonValue").get(0).get("currency").asString()).isEqualTo("USD");
		assertThat(r1.get("wonValue").get(0).get("value").asString()).isEqualTo("15000.00"); // 9000 + 6000 (partial)
		assertThat(r1.get("lostReasons").get(0).get("key").asString()).isEqualTo("PRICE");
		assertThat(r1.get("competitorOrigins").get(0).get("key").asString()).isEqualTo("CN");
		assertThat(r1.get("winRate").asString()).isEqualTo("0.6667");
		assertThat(r2.get("quotedTons").get("incomplete").asBoolean()).isTrue();
		assertThat(r2.get("countByStatus").get("EXPIRED").asInt()).isEqualTo(1);
		assertThat(r2.get("winRate").asString()).isEqualTo("0.0000");

		api(403, "GET", "/api/quotes/summary", null, rep1Token);
		api(400, "GET", "/api/quotes/summary?from=2026-12-01&to=2026-11-01", null, managerToken);
	}
}
