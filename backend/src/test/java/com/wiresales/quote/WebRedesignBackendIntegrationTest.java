package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Web redesign, backend part (docs/features/web-redesign.md section 7): BE-12 my-focus, BE-13 Ertele, BE-14 followUp
 * list filters, BE-17 approval totals. Today is Monday 2026-11-09, so the week ends on Sunday 2026-11-15.
 */
class WebRedesignBackendIntegrationTest extends AbstractQuoteIntegrationTest {

	private static final LocalDate T = TODAY;

	private String customerId;
	private String overdue3; // follow-up 3 days ago
	private String overdue30; // exactly 30 days late: still "overdue"
	private String old31; // 31 days late: only counted
	private String dueToday; // follow-up today
	private String expiresToday; // follow-up in 5 days, validity ends today
	private String expiresIn2; // follow-up in 2 days, validity ends in 2 days
	private String sunday; // follow-up on the Sunday of this week
	private String nextWeek; // follow-up next Monday: in no list
	private String overdueAndExpiring; // follow-up 1 day ago and validity ends today: OVERDUE wins
	private String expired; // expired 2 days ago

	private String sent(String token, String tons, LocalDate followUp, LocalDate validUntil) throws Exception {
		String id = sentQuote(token, customerId, tons, "900").get("id").asString();
		jdbc.update("update quote set next_follow_up_date = ?, valid_until = ? where id = ?::uuid", followUp, validUntil, id);
		return id;
	}

	@BeforeEach
	void fixture() throws Exception {
		customerId = customer(rep1Token, "Focus Tel", "DE");
		overdue3 = sent(rep1Token, "10", T.minusDays(3), T.plusDays(10));
		overdue30 = sent(rep1Token, "11", T.minusDays(30), T.plusDays(10));
		old31 = sent(rep1Token, "12", T.minusDays(31), T.plusDays(10));
		dueToday = sent(rep1Token, "13", T, T.plusDays(10));
		expiresToday = sent(rep1Token, "14", T.plusDays(5), T);
		expiresIn2 = sent(rep1Token, "15", T.plusDays(2), T.plusDays(2));
		sunday = sent(rep1Token, "16", T.plusDays(6), T.plusDays(20));
		nextWeek = sent(rep1Token, "17", T.plusDays(7), T.plusDays(20));
		overdueAndExpiring = sent(rep1Token, "18", T.minusDays(1), T);
		expired = sentQuote(rep1Token, customerId, "19", "900").get("id").asString();
		jdbc.update("update quote set status = 'EXPIRED', valid_until = ?, next_follow_up_date = null where id = ?::uuid",
				T.minusDays(2), expired);
	}

	private JsonNode focus(String query, String token) throws Exception {
		return api(200, "GET", "/api/quotes/my-focus" + query, null, token);
	}

	private static JsonNode byId(JsonNode list, String id) {
		return list.valueStream().filter(n -> n.get("id").asString().equals(id)).findFirst().orElseThrow();
	}

	// --------------------------------------------------------------------------------------- BE-12

	@Test
	void focusPutsEveryQuoteInOneGroupWithOneReason() throws Exception {
		JsonNode f = focus("", rep1Token);
		// Most overdue first; the quote that is overdue and expires today is OVERDUE (precedence).
		assertThat(ids(f.get("overdue"))).containsExactly(overdue30, overdue3, overdueAndExpiring);
		assertThat(byId(f.get("overdue"), overdue3).get("reason").get("code").asString()).isEqualTo("OVERDUE");
		assertThat(byId(f.get("overdue"), overdue3).get("reason").get("days").asInt()).isEqualTo(3);
		assertThat(byId(f.get("overdue"), overdue3).get("reason").get("date").asString()).isEqualTo(T.minusDays(3).toString());
		assertThat(byId(f.get("overdue"), overdueAndExpiring).get("reason").get("code").asString()).isEqualTo("OVERDUE");

		assertThat(ids(f.get("today"))).containsExactlyInAnyOrder(dueToday, expiresToday);
		assertThat(byId(f.get("today"), dueToday).get("reason").get("code").asString()).isEqualTo("FOLLOW_UP_TODAY");
		assertThat(byId(f.get("today"), expiresToday).get("reason").get("code").asString()).isEqualTo("EXPIRES_TODAY");

		assertThat(ids(f.get("thisWeek"))).containsExactly(expiresIn2, sunday);
		JsonNode exp = byId(f.get("thisWeek"), expiresIn2);
		assertThat(exp.get("reason").get("code").asString()).isEqualTo("EXPIRES_ON"); // EXPIRES_ON beats FOLLOW_UP_ON
		assertThat(exp.get("reason").get("days").asInt()).isEqualTo(2);
		assertThat(exp.get("reason").get("date").asString()).isEqualTo(T.plusDays(2).toString());
		JsonNode sun = byId(f.get("thisWeek"), sunday);
		assertThat(sun.get("reason").get("code").asString()).isEqualTo("FOLLOW_UP_ON");
		assertThat(sun.get("reason").get("date").asString()).isEqualTo("2026-11-15");

		assertThat(ids(f.get("recentlyExpired"))).containsExactly(expired);
		assertThat(f.get("recentlyExpired").get(0).get("reason").get("code").asString()).isEqualTo("EXPIRED");
		assertThat(f.get("recentlyExpired").get(0).get("reason").get("days").asInt()).isEqualTo(2);

		// old31 and nextWeek are in no list; old31 is counted.
		List<String> all = new java.util.ArrayList<>();
		for (String g : List.of("overdue", "today", "thisWeek")) {
			all.addAll(ids(f.get(g)));
		}
		assertThat(all).doesNotContain(old31, nextWeek).doesNotHaveDuplicates().hasSize(7);
		JsonNode counts = f.get("counts");
		assertThat(counts.get("overdue").asInt()).isEqualTo(3);
		assertThat(counts.get("today").asInt()).isEqualTo(2);
		assertThat(counts.get("thisWeek").asInt()).isEqualTo(2);
		assertThat(counts.get("overdueOld").asInt()).isEqualTo(1);
		assertThat(counts.get("recentlyExpired").asInt()).isEqualTo(1);
		assertThat(f.get("oldOverdueDays").asInt()).isEqualTo(30);
		assertThat(f.get("weekEnd").asString()).isEqualTo("2026-11-15");

		// Items carry the QuoteSummary fields flat, plus version and the postpone streak.
		JsonNode item = byId(f.get("overdue"), overdue3);
		assertThat(item.get("quoteNo").asString()).startsWith("Q-");
		assertThat(item.get("customer").get("name").asString()).isEqualTo("Focus Tel");
		assertThat(item.get("quoteTotal").asString()).isEqualTo("9000.00");
		assertThat(item.get("totalTons").asString()).isEqualTo("10.000");
		assertThat(item.get("version").isInt()).isTrue();
		assertThat(item.get("consecutivePostpones").asInt()).isZero();
	}

	@Test
	void focusLimitCapsTheListsButNotTheCounts() throws Exception {
		JsonNode f = focus("?limit=2", rep1Token);
		assertThat(ids(f.get("overdue"))).containsExactly(overdue30, overdue3);
		assertThat(f.get("counts").get("overdue").asInt()).isEqualTo(3);
		assertThat(api(400, "GET", "/api/quotes/my-focus?limit=0", null, rep1Token).get("details").get("fields").has("limit")).isTrue();
		api(400, "GET", "/api/quotes/my-focus?limit=101", null, rep1Token);
	}

	@Test
	void focusOwnerIdIsForManagersOnlyAndOtherRepsSeeNothingOfRep1() throws Exception {
		JsonNode asManager = focus("?ownerId=" + rep1.getId(), managerToken);
		assertThat(ids(asManager.get("overdue"))).containsExactly(overdue30, overdue3, overdueAndExpiring);
		assertThat(focus("", managerToken).get("counts").get("overdue").asInt()).isZero(); // the manager's own list
		assertThat(api(403, "GET", "/api/quotes/my-focus?ownerId=" + rep1.getId(), null, rep2Token).get("code").asString())
				.isEqualTo("FORBIDDEN");
		// A rep may pass their own id.
		assertThat(focus("?ownerId=" + rep1.getId(), rep1Token).get("counts").get("today").asInt()).isEqualTo(2);
		assertThat(focus("", rep2Token).get("counts").get("overdue").asInt()).isZero();
	}

	@Test
	void focusOnASundayEndsTheWeekToday() throws Exception {
		advanceDays(6); // Sunday 2026-11-15
		JsonNode f = focus("", rep1Token);
		assertThat(f.get("weekEnd").asString()).isEqualTo("2026-11-15");
		assertThat(ids(f.get("today"))).contains(sunday);
		assertThat(f.get("thisWeek").valueStream().map(n -> n.get("reason").get("code").asString()).toList())
				.doesNotContain("FOLLOW_UP_ON");
	}

	// --------------------------------------------------------------------------------------- BE-14

	@Test
	void followUpFiltersReturnTheSameQuotesAsTheFocusGroups() throws Exception {
		JsonNode f = focus("?limit=100", rep1Token);
		for (String path : List.of("mine", "my-open", "team")) {
			String token = path.equals("team") ? managerToken : rep1Token;
			assertThat(ids(api(200, "GET", "/api/quotes/" + path + "?followUp=overdue", null, token).get("items")))
					.containsExactlyInAnyOrderElementsOf(ids(f.get("overdue")));
			assertThat(ids(api(200, "GET", "/api/quotes/" + path + "?followUp=today", null, token).get("items")))
					.containsExactlyInAnyOrderElementsOf(ids(f.get("today")));
			assertThat(ids(api(200, "GET", "/api/quotes/" + path + "?followUp=week", null, token).get("items")))
					.containsExactlyInAnyOrderElementsOf(ids(f.get("thisWeek")));
			assertThat(ids(api(200, "GET", "/api/quotes/" + path + "?followUp=overdueOld", null, token).get("items")))
					.containsExactly(old31);
		}
		// Paged, with the usual sort.
		JsonNode page = api(200, "GET", "/api/quotes/mine?followUp=overdue&sort=nextFollowUpDate&dir=asc&size=2", null, rep1Token);
		assertThat(ids(page.get("items"))).containsExactly(overdue30, overdue3);
		assertThat(page.get("totalItems").asInt()).isEqualTo(3);
		// "due" keeps its meaning (today or earlier), and unknown values are still rejected.
		assertThat(ids(api(200, "GET", "/api/quotes/mine?followUp=due", null, rep1Token).get("items")))
				.containsExactlyInAnyOrder(overdue3, overdue30, old31, dueToday, overdueAndExpiring);
		assertThat(api(400, "GET", "/api/quotes/mine?followUp=later", null, rep1Token).get("code").asString())
				.isEqualTo("VALIDATION_ERROR");
	}

	// --------------------------------------------------------------------------------------- BE-13

	private JsonNode reschedule(int status, String token, String id, String date, Integer version, String note) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("nextFollowUpDate", date);
		if (version != null) {
			body.put("version", version);
		}
		if (note != null) {
			body.put("note", note);
		}
		return api(status, "PATCH", "/api/quotes/" + id + "/next-follow-up", body, token);
	}

	private JsonNode detail(String id) throws Exception {
		return api(200, "GET", "/api/quotes/" + id, null, rep1Token);
	}

	@Test
	void postponeMovesTheDateAndRecordsARescheduleThatIsNoFollowUp() throws Exception {
		int version = detail(overdue3).get("version").asInt();
		JsonNode d = reschedule(200, rep1Token, overdue3, T.plusDays(1).toString(), version, null);
		assertThat(d.get("nextFollowUpDate").asString()).isEqualTo(T.plusDays(1).toString());
		assertThat(d.get("consecutivePostpones").asInt()).isEqualTo(1);
		assertThat(d.get("version").asInt()).isGreaterThan(version);
		JsonNode last = d.get("activities").get(d.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("RESCHEDULE");
		assertThat(last.get("fromDate").asString()).isEqualTo(T.minusDays(3).toString());
		assertThat(last.get("toDate").asString()).isEqualTo(T.plusDays(1).toString());
		assertThat(last.get("userName").asString()).isEqualTo("Can Rep");
		assertThat(d.get("status").asString()).isEqualTo("SENT");

		// It left the overdue group and is not a logged follow-up in R5.
		assertThat(ids(focus("", rep1Token).get("overdue"))).doesNotContain(overdue3);
		JsonNode r5 = api(200, "GET", "/api/reports/follow-up?from=2026-11-01&to=2026-11-30", null, managerToken);
		JsonNode row = r5.get("reps").valueStream().filter(r -> r.get("repId").asString().equals(rep1.getId().toString()))
				.findFirst().orElseThrow();
		assertThat(row.get("followUpsLogged").get("total").asInt()).isZero();
	}

	@Test
	void postponeToASaturdayAnswersWithTheWeekendWarning() throws Exception {
		JsonNode d = reschedule(200, rep1Token, overdue3, "2026-11-14", null, null);
		assertThat(d.get("warnings").valueStream().map(w -> w.get("code").asString()).toList()).contains("FOLLOW_UP_WEEKEND");
	}

	@Test
	void postponeFollowsTheDateRulesOfTheFollowUp() throws Exception {
		JsonNode past = reschedule(400, rep1Token, overdue3, T.minusDays(1).toString(), null, null);
		assertThat(past.get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(past.get("details").get("fields").get("nextFollowUpDate").asString()).contains("geçerlilik");
		reschedule(400, rep1Token, overdue3, T.plusDays(11).toString(), null, null); // validity ends in 10 days
		reschedule(200, rep1Token, overdue3, T.plusDays(10).toString(), null, null); // the validity end itself is fine
		// Same date as now is not a postponement.
		assertThat(reschedule(400, rep1Token, dueToday, T.toString(), null, null).get("details").get("fields")
				.has("nextFollowUpDate")).isTrue();
		// Missing date.
		api(400, "PATCH", "/api/quotes/" + dueToday + "/next-follow-up", Map.of(), rep1Token);
	}

	@Test
	void postponeNeedsAReasonFromTheSecondTimeInARowUntilAContactIsLogged() throws Exception {
		reschedule(200, rep1Token, dueToday, T.plusDays(1).toString(), null, null);
		JsonNode second = reschedule(400, rep1Token, dueToday, T.plusDays(2).toString(), null, null);
		assertThat(second.get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(second.get("details").get("fields").get("note").asString()).contains("neden");
		reschedule(400, rep1Token, dueToday, T.plusDays(2).toString(), null, "   "); // blank is no reason
		JsonNode ok = reschedule(200, rep1Token, dueToday, T.plusDays(2).toString(), null, "Müşteri seyahatte");
		assertThat(ok.get("consecutivePostpones").asInt()).isEqualTo(2);
		JsonNode last = ok.get("activities").get(ok.get("activities").size() - 1);
		assertThat(last.get("note").asString()).isEqualTo("Müşteri seyahatte");
		assertThat(byId(focus("?limit=100", rep1Token).get("thisWeek"), dueToday).get("consecutivePostpones").asInt()).isEqualTo(2);

		// A logged contact starts the count again.
		followUp(rep1Token, dueToday, followUp("NO_RESPONSE", T.plusDays(3).toString()));
		JsonNode afterContact = detail(dueToday);
		assertThat(afterContact.get("consecutivePostpones").asInt()).isZero();
		JsonNode again = reschedule(200, rep1Token, dueToday, T.plusDays(4).toString(), null, null);
		assertThat(again.get("consecutivePostpones").asInt()).isEqualTo(1);
	}

	@Test
	void postponeIsForTheOwnerOfALiveQuoteAndChecksTheVersion() throws Exception {
		int version = detail(overdue3).get("version").asInt();
		reschedule(404, rep2Token, overdue3, T.plusDays(1).toString(), null, null);
		assertThat(reschedule(403, managerToken, overdue3, T.plusDays(1).toString(), null, null).get("code").asString())
				.isEqualTo("FORBIDDEN");
		assertThat(reschedule(409, rep1Token, overdue3, T.plusDays(1).toString(), version + 5, null).get("code").asString())
				.isEqualTo("CONFLICT");
		assertThat(reschedule(409, rep1Token, expired, T.plusDays(1).toString(), null, null).get("code").asString())
				.isEqualTo("INVALID_STATE");
		String draft = createDraft(rep1Token, draft(customerId, line("TON", "5", "900", null))).get("id").asString();
		reschedule(409, rep1Token, draft, T.plusDays(1).toString(), null, null);
		followUp(rep1Token, overdue3, followUp("ACCEPTED", null));
		assertThat(reschedule(409, rep1Token, overdue3, T.plusDays(1).toString(), null, null).get("code").asString())
				.isEqualTo("INVALID_STATE");
	}

	// --------------------------------------------------------------------------------------- BE-17

	@Test
	void approvalsCarryTheQuoteCurrencyAndTotals() throws Exception {
		// A real request needs a price list with a floor; that is covered elsewhere, so insert the row directly.
		jdbc.update("insert into price_approval (id, quote_id, requested_by, status, reason, created_at, updated_at) "
				+ "values (gen_random_uuid(), ?::uuid, ?, 'PENDING', 'test', now(), now())", overdue3, rep1.getId());
		JsonNode page = api(200, "GET", "/api/price-approvals", null, managerToken);
		JsonNode a = page.get("items").get(0);
		assertThat(a.get("currency").asString()).isEqualTo("USD");
		assertThat(a.get("quoteTotal").asString()).isEqualTo("9000.00");
		assertThat(a.get("totalTons").asString()).isEqualTo("10.000");
		assertThat(a.get("tonsIncomplete").asBoolean()).isFalse();
	}
}
