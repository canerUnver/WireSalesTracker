package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.auth.CurrentUserProvider;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Follow-up logging for every outcome, close as lost, the daily expiry job and "My follow-ups". */
class QuoteFollowUpIntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	QuoteExpiryService expiry;
	@Autowired
	CurrentUserProvider currentUser;

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	private static JsonNode fields(JsonNode error) {
		return error.get("details").get("fields");
	}

	private JsonNode twoLineSentQuote(String token, String customerId) throws Exception {
		String id = createDraft(token, draft(customerId, line("TON", "20", "900", null), line("ROLL", "400", "10", "25")))
				.get("id").asString();
		return send(token, id, Map.of());
	}

	// ---------------------------------------------------------------- outcomes

	@Test
	void noResponseKeepsTheStatusAndMovesTheNextDate() throws Exception {
		String customerId = customer(rep1Token, "NoResp Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();

		JsonNode after = followUp(rep1Token, id, followUp("NO_RESPONSE", "2026-11-13"));
		assertThat(after.get("status").asString()).isEqualTo("SENT");
		assertThat(after.get("nextFollowUpDate").asString()).isEqualTo("2026-11-13");
		JsonNode last = after.get("activities").get(after.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("FOLLOW_UP");
		assertThat(last.get("channel").asString()).isEqualTo("PHONE");
		assertThat(last.get("outcome").asString()).isEqualTo("NO_RESPONSE");
		assertThat(after.get("activities")).hasSize(2); // sent + follow-up, no status change

		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", followUp("NO_RESPONSE", null), rep1Token))
				.has("nextFollowUpDate")).isTrue();
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", followUp("NO_RESPONSE", "2026-11-08"), rep1Token))
				.has("nextFollowUpDate")).isTrue();
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", followUp("NO_RESPONSE", "2026-11-17"), rep1Token))
				.has("nextFollowUpDate")).isTrue();
	}

	@Test
	void counterOfferMovesToNegotiatingStoresTargetPricesPerLineAndRequiresADate() throws Exception {
		String customerId = customer(rep1Token, "Counter Co", "DE");
		JsonNode quote = twoLineSentQuote(rep1Token, customerId);
		String id = quote.get("id").asString();
		String tonLine = quote.get("lines").get(0).get("id").asString();

		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", followUp("COUNTER_OFFER", null), rep1Token))
				.has("nextFollowUpDate")).isTrue();

		Map<String, Object> body = followUp("COUNTER_OFFER", "2026-11-12");
		body.put("targetPrices", List.of(Map.of("quoteLineId", tonLine, "targetPrice", "850")));
		body.put("note", "Wants 850");
		JsonNode after = followUp(rep1Token, id, body);

		assertThat(after.get("status").asString()).isEqualTo("NEGOTIATING");
		assertThat(after.get("nextFollowUpDate").asString()).isEqualTo("2026-11-12");
		JsonNode acts = after.get("activities");
		assertThat(acts).hasSize(3); // sent, follow-up, status change
		assertThat(acts.get(1).get("type").asString()).isEqualTo("FOLLOW_UP");
		assertThat(acts.get(1).get("note").asString()).isEqualTo("Wants 850");
		assertThat(acts.get(1).get("targetPrices")).hasSize(1);
		assertThat(acts.get(1).get("targetPrices").get(0).get("targetPrice").asString()).isEqualTo("850.00");
		assertThat(acts.get(1).get("targetPrices").get(0).get("quoteLineId").asString()).isEqualTo(tonLine);
		assertThat(acts.get(2).get("type").asString()).isEqualTo("STATUS_CHANGE");
		assertThat(acts.get(2).get("toStatus").asString()).isEqualTo("NEGOTIATING");

		// QUESTIONS on a NEGOTIATING quote writes no second status change.
		JsonNode again = followUp(rep1Token, id, followUp("QUESTIONS", "2026-11-13"));
		assertThat(again.get("activities")).hasSize(4);
	}

	@Test
	void badTargetPricesAreRejected() throws Exception {
		String customerId = customer(rep1Token, "Target Co", "DE");
		JsonNode quote = twoLineSentQuote(rep1Token, customerId);
		String id = quote.get("id").asString();
		String lineId = quote.get("lines").get(0).get("id").asString();

		for (Object targets : List.of(
				List.of(Map.of("quoteLineId", lineId, "targetPrice", "0")),
				List.of(Map.of("quoteLineId", java.util.UUID.randomUUID().toString(), "targetPrice", "10")),
				List.of(Map.of("quoteLineId", lineId, "targetPrice", "10"), Map.of("quoteLineId", lineId, "targetPrice", "11")))) {
			Map<String, Object> body = followUp("COUNTER_OFFER", "2026-11-12");
			body.put("targetPrices", targets);
			assertThat(code(api(400, "POST", "/api/quotes/" + id + "/follow-ups", body, rep1Token))).isEqualTo("VALIDATION_ERROR");
		}
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void acceptedWithoutQuantitiesIsAFullWin() throws Exception {
		String customerId = customer(rep1Token, "Full Win Co", "DE");
		JsonNode quote = twoLineSentQuote(rep1Token, customerId);
		String id = quote.get("id").asString();

		Map<String, Object> body = followUp("ACCEPTED", null);
		body.put("orderReference", "SO-1234");
		JsonNode won = followUp(rep1Token, id, body);

		assertThat(won.get("status").asString()).isEqualTo("WON");
		assertThat(won.get("wonTotal").asString()).isEqualTo(won.get("quoteTotal").asString());
		assertThat(won.get("wonTotal").asString()).isEqualTo("22000.00");
		assertThat(won.get("wonTotalTons").asString()).isEqualTo("30.000");
		assertThat(won.get("wonTonsIncomplete").asBoolean()).isFalse();
		assertThat(won.get("orderReference").asString()).isEqualTo("SO-1234");
		assertThat(won.path("nextFollowUpDate").isNull()).isTrue();
		assertThat(won.get("lines").get(1).get("wonQuantity").asString()).isEqualTo("400.000");
		assertThat(won.get("lines").get(1).get("wonTons").asString()).isEqualTo("10.000");
		assertThat(won.get("lines").get(1).get("wonValue").asString()).isEqualTo("4000.00");
	}

	@Test
	void aPartialWinCountsOnlyTheWonLines() throws Exception {
		String customerId = customer(rep1Token, "Partial Co", "DE");
		JsonNode quote = twoLineSentQuote(rep1Token, customerId);
		String id = quote.get("id").asString();
		String rollLine = quote.get("lines").get(1).get("id").asString();

		Map<String, Object> body = followUp("ACCEPTED", null);
		body.put("wonQuantities", List.of(Map.of("quoteLineId", rollLine, "wonQuantity", "0")));
		JsonNode won = followUp(rep1Token, id, body);

		assertThat(won.get("wonTotal").asString()).isEqualTo("18000.00"); // the TON line only
		assertThat(won.get("wonTotalTons").asString()).isEqualTo("20.000");
		assertThat(won.get("quoteTotal").asString()).isEqualTo("22000.00");
	}

	@Test
	void invalidWonQuantitiesAreRejected() throws Exception {
		String customerId = customer(rep1Token, "Won Bad Co", "DE");
		JsonNode quote = twoLineSentQuote(rep1Token, customerId);
		String id = quote.get("id").asString();
		String tonLine = quote.get("lines").get(0).get("id").asString();
		String rollLine = quote.get("lines").get(1).get("id").asString();

		for (List<Map<String, String>> won : List.of(
				List.of(Map.of("quoteLineId", tonLine, "wonQuantity", "0"), Map.of("quoteLineId", rollLine, "wonQuantity", "0")),
				List.of(Map.of("quoteLineId", tonLine, "wonQuantity", "20.001")),
				List.of(Map.of("quoteLineId", rollLine, "wonQuantity", "10.5")),
				List.of(Map.of("quoteLineId", rollLine, "wonQuantity", "-1")))) {
			Map<String, Object> body = followUp("ACCEPTED", null);
			body.put("wonQuantities", won);
			assertThat(code(api(400, "POST", "/api/quotes/" + id + "/follow-ups", body, rep1Token))).isEqualTo("VALIDATION_ERROR");
		}
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("status").asString()).isEqualTo("SENT");
		// ACCEPTED and REJECTED must not carry a next date.
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", followUp("ACCEPTED", "2026-11-12"), rep1Token))
				.has("nextFollowUpDate")).isTrue();
	}

	@Test
	void rejectedNeedsAReasonAndStoresTheCompetitor() throws Exception {
		String customerId = customer(rep1Token, "Lost Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();

		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", followUp("REJECTED", null), rep1Token))
				.has("lostReason")).isTrue();
		Map<String, Object> other = followUp("REJECTED", null);
		other.put("lostReason", "OTHER");
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", other, rep1Token)).has("lostNote")).isTrue();

		Map<String, Object> leadTime = followUp("REJECTED", null);
		leadTime.put("lostReason", "LEAD_TIME");
		leadTime.put("competitorOrigin", "CN");
		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/follow-ups", leadTime, rep1Token))).isEqualTo("VALIDATION_ERROR");

		Map<String, Object> price = followUp("REJECTED", null);
		price.put("lostReason", "PRICE");
		price.put("competitorOrigin", "CN");
		price.put("competitorPrice", "780.50");
		JsonNode lost = followUp(rep1Token, id, price);
		assertThat(lost.get("status").asString()).isEqualTo("LOST");
		assertThat(lost.get("lostReason").asString()).isEqualTo("PRICE");
		assertThat(lost.get("competitorOrigin").asString()).isEqualTo("CN");
		assertThat(lost.get("competitorPrice").asString()).isEqualTo("780.50");
		assertThat(lost.path("nextFollowUpDate").isNull()).isTrue();
	}

	@Test
	void aFollowUpOnAWonLostOrExpiredQuoteIsAnInvalidTransition() throws Exception {
		String customerId = customer(rep1Token, "Terminal Co", "DE");
		String won = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, won, followUp("ACCEPTED", null));
		String lost = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		Map<String, Object> reject = followUp("REJECTED", null);
		reject.put("lostReason", "PRICE");
		followUp(rep1Token, lost, reject);
		String expired = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		advanceDays(8);
		currentUser.runAsSystem(expiry::expireOverdue);

		for (String id : List.of(won, lost, expired)) {
			assertThat(code(api(409, "POST", "/api/quotes/" + id + "/follow-ups", followUp("NO_RESPONSE", "2026-11-18"), rep1Token)))
					.isEqualTo("INVALID_STATUS_TRANSITION");
		}
		// A DRAFT cannot be followed up either.
		String draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		api(409, "POST", "/api/quotes/" + draft + "/follow-ups", followUp("NO_RESPONSE", "2026-11-18"), rep1Token);
	}

	// ---------------------------------------------------------------- close as lost

	@Test
	void closeAsLostOnAnExpiredQuoteDefaultsToNoResponse() throws Exception {
		String customerId = customer(rep1Token, "Close Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		String live = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();

		// Only EXPIRED quotes can be closed this way.
		assertThat(code(api(409, "POST", "/api/quotes/" + live + "/close-lost", Map.of(), rep1Token))).isEqualTo("INVALID_STATUS_TRANSITION");

		advanceDays(8);
		assertThat(currentUser.callAsSystem(expiry::expireOverdue)).isEqualTo(2);
		api(404, "POST", "/api/quotes/" + id + "/close-lost", Map.of(), rep2Token);
		JsonNode lost = api(200, "POST", "/api/quotes/" + id + "/close-lost", Map.of(), rep1Token);
		assertThat(lost.get("status").asString()).isEqualTo("LOST");
		assertThat(lost.get("lostReason").asString()).isEqualTo("NO_RESPONSE");
		JsonNode last = lost.get("activities").get(lost.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("STATUS_CHANGE");
		assertThat(last.get("fromStatus").asString()).isEqualTo("EXPIRED");

		JsonNode custom = api(200, "POST", "/api/quotes/" + live + "/close-lost",
				Map.of("lostReason", "PRICE", "competitorOrigin", "IN", "competitorPrice", "700", "note", "Went with an Indian mill"),
				rep1Token);
		assertThat(custom.get("lostReason").asString()).isEqualTo("PRICE");
		assertThat(custom.get("competitorOrigin").asString()).isEqualTo("IN");
		assertThat(code(api(409, "POST", "/api/quotes/" + id + "/close-lost", Map.of(), rep1Token))).isEqualTo("INVALID_STATUS_TRANSITION");
	}

	@Test
	void closeAsLostAppliesTheCompetitorAndNoteRules() throws Exception {
		String customerId = customer(rep1Token, "Close Rules Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		advanceDays(8);
		currentUser.runAsSystem(expiry::expireOverdue);

		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/close-lost", Map.of("lostReason", "OTHER"), rep1Token)))
				.isEqualTo("VALIDATION_ERROR");
		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/close-lost", Map.of("competitorOrigin", "CN"), rep1Token)))
				.isEqualTo("VALIDATION_ERROR");
	}

	// ------------------------------------------------------------------ expiry job

	@Test
	void theDailyJobExpiresOverdueQuotesWritesASystemActivityAndIsIdempotent() throws Exception {
		String customerId = customer(rep1Token, "Expiry Co", "DE");
		String sent = sentQuote(rep1Token, customerId, "10", "900").get("id").asString(); // valid until 11-16
		String negotiating = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, negotiating, followUp("QUESTIONS", "2026-11-12"));
		String draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		String won = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, won, followUp("ACCEPTED", null));

		// On the last valid day nothing expires.
		advanceDays(7); // 2026-11-16
		assertThat(currentUser.callAsSystem(expiry::expireOverdue)).isZero();

		// The next morning at 06:00 Istanbul (03:00 UTC) the job runs.
		clock.set(Instant.parse("2026-11-17T03:00:00Z"));
		login();
		assertThat(currentUser.callAsSystem(expiry::expireOverdue)).isEqualTo(2);

		for (String id : List.of(sent, negotiating)) {
			JsonNode q = api(200, "GET", "/api/quotes/" + id, null, rep1Token);
			assertThat(q.get("status").asString()).isEqualTo("EXPIRED");
			assertThat(q.path("nextFollowUpDate").isNull()).isTrue();
			JsonNode acts = q.get("activities");
			JsonNode system = acts.get(acts.size() - 1);
			assertThat(system.get("type").asString()).isEqualTo("SYSTEM");
			assertThat(system.get("note").asString()).isEqualTo("Otomatik olarak süresi doldu");
			assertThat(system.path("userId").isNull()).isTrue();
			assertThat(system.path("userName").isNull()).isTrue(); // the app shows "System"
		}
		assertThat(api(200, "GET", "/api/quotes/" + draft, null, rep1Token).get("status").asString()).isEqualTo("DRAFT");
		assertThat(api(200, "GET", "/api/quotes/" + won, null, rep1Token).get("status").asString()).isEqualTo("WON");

		int activitiesBefore = jdbc.queryForObject("select count(*) from quote_activity", Integer.class);
		assertThat(currentUser.callAsSystem(expiry::expireOverdue)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from quote_activity", Integer.class)).isEqualTo(activitiesBefore);
		assertThat(jdbc.queryForObject("select count(*) from quote_activity where user_id is null", Integer.class)).isEqualTo(4);
	}

	// ----------------------------------------------------------------- my follow-ups

	@Test
	void myFollowUpsShowsOnlyOwnDueQuotesMostOverdueFirstAndRecentlyExpired() throws Exception {
		String customerId = customer(rep1Token, "Lists Co", "DE");
		// A: sent Monday 11-09, follow-up Thursday 11-12, total 9,000
		String a = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		// B: same follow-up date but a bigger total (20,000), so it ranks before A on the tie
		String b = sentQuote(rep1Token, customerId, "20", "1000").get("id").asString();
		// R2: another rep's quote, never in rep1's list
		String other = sentQuote(rep2Token, customer(rep2Token, "Lists Co 2", "DE"), "10", "900").get("id").asString();

		advanceDays(1); // Tuesday 11-10
		// C: sent Tuesday, follow-up Friday 11-13
		String c = sentQuote(rep1Token, customerId, "5", "900").get("id").asString();
		// D: pushed out to 11-16 by a follow-up
		String d = sentQuote(rep1Token, customerId, "5", "900").get("id").asString();
		followUp(rep1Token, d, followUp("CUSTOMER_CONSIDERING", "2026-11-16"));
		String draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();

		assertThat(api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token).get("due")).isEmpty();

		advanceDays(3); // Friday 11-13: A, B due since 11-12 (1 day overdue), C due today
		JsonNode lists = api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token);
		JsonNode due = lists.get("due");
		assertThat(ids(due)).containsExactly(b, a, c);
		assertThat(due.get(0).get("daysOverdue").asInt()).isEqualTo(1);
		assertThat(due.get(2).get("daysOverdue").asInt()).isZero();
		assertThat(due.get(0).get("daysLeft").asInt()).isEqualTo(3); // valid until 11-16
		assertThat(due.get(0).get("quoteTotal").asString()).isEqualTo("20000.00");
		assertThat(due.get(0).get("customer").get("name").asString()).isEqualTo("Lists Co");
		assertThat(ids(due)).doesNotContain(other, draft, d);
		assertThat(lists.get("recentlyExpired")).isEmpty();

		// A is followed up, so it leaves the due list.
		followUp(rep1Token, a, followUp("NO_RESPONSE", "2026-11-16"));
		assertThat(ids(api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token).get("due"))).containsExactly(b, c);

		// After the validity ended (11-16), A and B are expired and show under "recently expired" for 7 days.
		// C is valid until 11-17 and D is due on 11-16, so both are still live and due.
		clock.set(Instant.parse("2026-11-17T03:00:00Z"));
		login();
		currentUser.runAsSystem(expiry::expireOverdue);
		JsonNode afterExpiry = api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token);
		assertThat(ids(afterExpiry.get("recentlyExpired"))).containsExactlyInAnyOrder(a, b);
		assertThat(ids(afterExpiry.get("due"))).containsExactly(c, d);
		assertThat(ids(api(200, "GET", "/api/quotes/my-follow-ups", null, rep2Token).get("recentlyExpired"))).containsExactly(other);

		advanceDays(8); // validUntil 11-16 is now 9 days ago
		assertThat(api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token).get("recentlyExpired")).isEmpty();
	}

	@Test
	void myFollowUpsAreOwnEvenForAManager() throws Exception {
		String customerId = customer(rep1Token, "Mgr Co", "DE");
		sentQuote(rep1Token, customerId, "10", "900");
		advanceDays(3);
		assertThat(api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token).get("due")).hasSize(1);
		assertThat(api(200, "GET", "/api/quotes/my-follow-ups", null, managerToken).get("due")).isEmpty();
	}

	@Test
	void myOpenQuotesFilterByStatusAndSortByValidUntilWithDraftsLast() throws Exception {
		String customerId = customer(rep1Token, "Open Co", "DE");
		String draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		String late = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		send(rep1Token, late, Map.of("validityDays", 20));
		String soon = createDraft(rep1Token, draft(customerId, line("TON", "60", "900", null), line("ROLL", "1", "1", null))).get("id").asString();
		send(rep1Token, soon, Map.of("validityDays", 3));
		String negotiating = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, negotiating, followUp("QUESTIONS", "2026-11-12"));
		String won = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, won, followUp("ACCEPTED", null));

		JsonNode all = api(200, "GET", "/api/quotes/my-open", null, rep1Token);
		assertThat(ids(all.get("items"))).containsExactly(soon, negotiating, late, draft);
		assertThat(all.get("totalItems").asInt()).isEqualTo(4);
		JsonNode first = all.get("items").get(0);
		assertThat(first.get("totalTons").asString()).isEqualTo("60.000");
		assertThat(first.get("tonsIncomplete").asBoolean()).isTrue();
		assertThat(first.get("containerEstimate").asString()).isEqualTo("2.4");
		assertThat(first.get("freightIncluded").asBoolean()).isFalse();
		assertThat(first.get("owner").get("fullName").asString()).isEqualTo("Can Rep");

		assertThat(ids(api(200, "GET", "/api/quotes/my-open?status=SENT", null, rep1Token).get("items"))).containsExactly(soon, late);
		assertThat(ids(api(200, "GET", "/api/quotes/my-open?status=DRAFT", null, rep1Token).get("items"))).containsExactly(draft);
		api(400, "GET", "/api/quotes/my-open?status=WON", null, rep1Token);
		assertThat(api(200, "GET", "/api/quotes/my-open?size=2&page=1", null, rep1Token).get("items")).hasSize(2);
		assertThat(api(200, "GET", "/api/quotes/my-open", null, rep2Token).get("items")).isEmpty();
	}
}
