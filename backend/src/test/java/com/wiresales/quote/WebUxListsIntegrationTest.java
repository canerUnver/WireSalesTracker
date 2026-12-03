package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Web UX improvements, backend part (docs/features/web-ux-improvements.md section 9): BE-01 / BE-03 quote list filters
 * and sort, BE-02 follow-up limit and counts, BE-04 awaiting orders, BE-05 customer list, BE-06 team badges.
 * Today is Monday 2026-11-09.
 */
class WebUxListsIntegrationTest extends AbstractQuoteIntegrationTest {

	private static final LocalDate T = TODAY;

	private String alfa;
	private String celik;
	private String cem;
	private String delta;
	private String zeta;
	/** SENT quotes of rep1: q1 Alfa 10 t, q2 Cel (Turkish C-cedilla) 20 t, q3 Cem 30 t, q4 Delta 40 t; plus a DRAFT for Zeta. */
	private String q1;
	private String q2;
	private String q3;
	private String q4;
	private String draft;

	private String sentAndShift(String customerId, String tons, String sentAt, String nextFollowUp, String validUntil)
			throws Exception {
		String id = sentQuote(rep1Token, customerId, tons, "900").get("id").asString();
		jdbc.update("update quote set sent_at = ?, next_follow_up_date = ?, valid_until = ? where id = ?::uuid",
				LocalDate.parse(sentAt), LocalDate.parse(nextFollowUp), LocalDate.parse(validUntil), id);
		return id;
	}

	@BeforeEach
	void fixture() throws Exception {
		alfa = customer(rep1Token, "Alfa Tel", "DE");
		celik = customer(rep1Token, "Çelik Tel", "TR");
		cem = customer(rep1Token, "Cem Tel", "DE");
		delta = customer(rep1Token, "Delta Tel", "FR");
		zeta = customer(rep1Token, "Zeta Tel", "FR");
		q1 = sentAndShift(alfa, "10", "2026-11-01", "2026-11-05", "2026-11-20"); // follow-up due
		q2 = sentAndShift(celik, "20", "2026-11-03", "2026-11-12", "2026-11-10"); // expiring soon
		q3 = sentAndShift(cem, "30", "2026-11-02", "2026-11-09", "2026-11-30"); // follow-up due today
		q4 = sentAndShift(delta, "40", "2026-11-05", "2026-11-20", "2026-11-25");
		draft = createDraft(rep1Token, draft(zeta, line("TON", "10", "900", null))).get("id").asString();
	}

	private List<String> mine(String query) throws Exception {
		return ids(api(200, "GET", "/api/quotes/mine" + query, null, rep1Token).get("items"));
	}

	// ------------------------------------------------------------------------------- BE-01, BE-03

	@Test
	void ownListsFilterByDueFollowUpAndExpiringSoon() throws Exception {
		assertThat(mine("?followUp=due")).containsExactlyInAnyOrder(q1, q3);
		assertThat(mine("?expiring=soon")).containsExactly(q2);
		assertThat(mine("?followUp=due&expiring=soon")).isEmpty();
		assertThat(ids(api(200, "GET", "/api/quotes/my-open?followUp=due", null, rep1Token).get("items")))
				.containsExactlyInAnyOrder(q1, q3);
		assertThat(ids(api(200, "GET", "/api/quotes/my-open?expiring=soon", null, rep1Token).get("items"))).containsExactly(q2);
		// The team list uses the same rule over all reps.
		String other = customer(rep2Token, "Other Tel", "DE");
		String o = sentQuote(rep2Token, other, "5", "900").get("id").asString();
		jdbc.update("update quote set next_follow_up_date = ? where id = ?::uuid", T.minusDays(1), o);
		assertThat(ids(api(200, "GET", "/api/quotes/team?followUp=due", null, managerToken).get("items")))
				.containsExactlyInAnyOrder(q1, q3, o);
		assertThat(ids(api(200, "GET", "/api/quotes/team?expiring=soon", null, managerToken).get("items"))).containsExactly(q2);
		// Not a typo-tolerant filter.
		assertThat(api(400, "GET", "/api/quotes/mine?followUp=someday", null, rep1Token).get("details").get("fields")
				.has("followUp")).isTrue();
		assertThat(api(400, "GET", "/api/quotes/mine?expiring=today", null, rep1Token).get("details").get("fields")
				.has("expiring")).isTrue();
	}

	@Test
	void mineAndTeamDefaultToNewestSentFirstWithDraftsLast() throws Exception {
		assertThat(mine("")).containsExactly(q4, q2, q3, q1, draft);
		assertThat(ids(api(200, "GET", "/api/quotes/team", null, managerToken).get("items"))).containsExactly(q4, q2, q3, q1, draft);
		// my-open keeps its validUntil ascending default (DRAFT last).
		assertThat(ids(api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items")))
				.containsExactly(q2, q1, q4, q3, draft);
	}

	@Test
	void quoteListsSortByTheAllowedKeysInBothDirections() throws Exception {
		assertThat(mine("?sort=sentAt&dir=asc")).containsExactly(q1, q3, q2, q4, draft); // rows without a value stay last
		assertThat(mine("?sort=customer")).containsExactly(q1, q3, q2, q4, draft); // Alfa, Cem, Çelik, Delta, Zeta
		assertThat(mine("?sort=customer&dir=desc")).containsExactly(draft, q4, q2, q3, q1);
		assertThat(mine("?sort=validUntil&dir=desc&status=SENT")).containsExactly(q3, q4, q1, q2);
		assertThat(mine("?sort=nextFollowUpDate&status=SENT")).containsExactly(q1, q3, q2, q4);
		assertThat(mine("?sort=tons&dir=desc&status=SENT")).containsExactly(q4, q3, q2, q1);
		assertThat(mine("?sort=tons&status=SENT")).containsExactly(q1, q2, q3, q4);
		assertThat(mine("?sort=status&status=SENT&status=DRAFT")).hasSize(5).first().isEqualTo(draft); // DRAFT sorts before SENT
		assertThat(ids(api(200, "GET", "/api/quotes/team?sort=customer&status=SENT", null, managerToken).get("items")))
				.containsExactly(q1, q3, q2, q4);
		assertThat(ids(api(200, "GET", "/api/quotes/my-open?sort=sentAt&dir=desc&status=SENT", null, rep1Token).get("items")))
				.containsExactly(q4, q2, q3, q1);
		// A direction without a sort applies to the default key.
		assertThat(mine("?dir=asc")).containsExactly(q1, q3, q2, q4, draft);
	}

	@Test
	void unknownSortKeysAndDirectionsAreValidationErrors() throws Exception {
		JsonNode bad = api(400, "GET", "/api/quotes/mine?sort=price", null, rep1Token);
		assertThat(bad.get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(bad.get("details").get("fields").has("sort")).isTrue();
		assertThat(api(400, "GET", "/api/quotes/team?dir=sideways", null, managerToken).get("details").get("fields").has("dir"))
				.isTrue();
		api(400, "GET", "/api/quotes/my-open?sort=owner", null, rep1Token);
	}

	@Test
	void teamStatusTakesAListAndThePageSizeIsCappedAtOneHundred() throws Exception {
		assertThat(ids(api(200, "GET", "/api/quotes/team?status=DRAFT&status=SENT", null, managerToken).get("items")))
				.containsExactly(q4, q2, q3, q1, draft);
		assertThat(ids(api(200, "GET", "/api/quotes/team?status=DRAFT,SENT", null, managerToken).get("items")))
				.containsExactly(q4, q2, q3, q1, draft);
		assertThat(ids(api(200, "GET", "/api/quotes/team?status=DRAFT", null, managerToken).get("items"))).containsExactly(draft);
		assertThat(api(200, "GET", "/api/quotes/mine?size=500", null, rep1Token).get("size").asInt()).isEqualTo(100);
		JsonNode page = api(200, "GET", "/api/quotes/mine?size=2&page=1", null, rep1Token);
		assertThat(ids(page.get("items"))).containsExactly(q3, q1);
		assertThat(page.get("totalItems").asInt()).isEqualTo(5);
	}

	// --------------------------------------------------------------------------------------- BE-02

	@Test
	void followUpsAreCappedByLimitAndCarryTheirFullCounts() throws Exception {
		String extra = sentAndShift(alfa, "5", "2026-11-04", "2026-11-02", "2026-11-25");
		JsonNode all = api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token);
		assertThat(ids(all.get("due"))).containsExactly(extra, q1, q3); // most overdue first
		assertThat(all.get("counts").get("due").asInt()).isEqualTo(3);
		assertThat(all.get("counts").get("expiringSoon").asInt()).isEqualTo(1);
		assertThat(all.get("counts").get("recentlyExpired").asInt()).isZero();

		JsonNode capped = api(200, "GET", "/api/quotes/my-follow-ups?limit=2", null, rep1Token);
		assertThat(ids(capped.get("due"))).containsExactly(extra, q1);
		assertThat(ids(capped.get("expiringSoon"))).containsExactly(q2);
		assertThat(capped.get("counts").get("due").asInt()).isEqualTo(3);
		assertThat(ids(api(200, "GET", "/api/quotes/my-follow-ups?limit=1", null, rep1Token).get("due"))).containsExactly(extra);

		// A recently expired quote is counted too.
		jdbc.update("update quote set status = 'EXPIRED', valid_until = ? where id = ?::uuid", T.minusDays(2), q4);
		JsonNode withExpired = api(200, "GET", "/api/quotes/my-follow-ups?limit=1", null, rep1Token);
		assertThat(ids(withExpired.get("recentlyExpired"))).containsExactly(q4);
		assertThat(withExpired.get("counts").get("recentlyExpired").asInt()).isEqualTo(1);

		assertThat(api(400, "GET", "/api/quotes/my-follow-ups?limit=0", null, rep1Token).get("details").get("fields")
				.has("limit")).isTrue();
		api(400, "GET", "/api/quotes/my-follow-ups?limit=101", null, rep1Token);
		// Other reps see nothing of rep1.
		JsonNode none = api(200, "GET", "/api/quotes/my-follow-ups?limit=5", null, rep2Token);
		assertThat(none.get("due")).isEmpty();
		assertThat(none.get("counts").get("due").asInt()).isZero();
	}

	// --------------------------------------------------------------------------------------- BE-04

	private String won(String token, String customerId, String tons) throws Exception {
		String id = sentQuote(token, customerId, tons, "900").get("id").asString();
		followUp(token, id, followUp("ACCEPTED", null));
		return id;
	}

	@Test
	void awaitingOrdersSayWhatIsMissingAndArePagedAndFilteredByOwner() throws Exception {
		String w1 = won(rep1Token, alfa, "10");
		String w2 = won(rep1Token, cem, "12");
		String other = customer(rep2Token, "Other Order Tel", "DE");
		String w3 = won(rep2Token, other, "7");
		jdbc.update("update quote set won_at = ? where id = ?::uuid", T.minusDays(3), w1);
		jdbc.update("update quote set won_at = ? where id = ?::uuid", T.minusDays(2), w2);

		JsonNode mineList = api(200, "GET", "/api/quotes/awaiting-confirmation", null, rep1Token);
		assertThat(ids(mineList.get("items"))).containsExactly(w1, w2);
		assertThat(mineList.get("totalItems").asInt()).isEqualTo(2);
		assertThat(mineList.get("page").asInt()).isZero();
		assertThat(mineList.get("size").asInt()).isEqualTo(50);
		JsonNode first = mineList.get("items").get(0);
		assertThat(first.get("advanceRequired").asBoolean()).isTrue();
		assertThat(first.get("lcRequired").asBoolean()).isTrue();
		assertThat(first.get("missing").toString()).isEqualTo("[\"PROFORMA\",\"ADVANCE\",\"LC\"]");

		api(200, "PATCH", "/api/quotes/" + w1 + "/order", Map.of("piDate", "2026-11-09", "advanceReceivedAt", "2026-11-09"), rep1Token);
		JsonNode afterPi = api(200, "GET", "/api/quotes/awaiting-confirmation", null, rep1Token).get("items").get(0);
		assertThat(afterPi.get("missing").toString()).isEqualTo("[\"LC\"]");

		JsonNode team = api(200, "GET", "/api/quotes/awaiting-confirmation", null, managerToken);
		assertThat(team.get("totalItems").asInt()).isEqualTo(3);
		assertThat(ids(api(200, "GET", "/api/quotes/awaiting-confirmation?ownerId=" + rep2.getId(), null, managerToken)
				.get("items"))).containsExactly(w3);
		JsonNode paged = api(200, "GET", "/api/quotes/awaiting-confirmation?size=2&page=1", null, managerToken);
		assertThat(ids(paged.get("items"))).containsExactly(w3);
		assertThat(paged.get("totalItems").asInt()).isEqualTo(3);
		assertThat(paged.get("size").asInt()).isEqualTo(2);
		api(403, "GET", "/api/quotes/awaiting-confirmation?ownerId=" + rep2.getId(), null, rep1Token);
		assertThat(api(200, "GET", "/api/quotes/awaiting-confirmation?size=1000", null, managerToken).get("size").asInt())
				.isEqualTo(100);
	}

	// --------------------------------------------------------------------------------------- BE-06

	@Test
	void managerBadgesCarryTeamCountsAndRepBadgesDoNot() throws Exception {
		String other = customer(rep2Token, "Badge Tel", "DE");
		String o = sentQuote(rep2Token, other, "5", "900").get("id").asString();
		jdbc.update("update quote set next_follow_up_date = ? where id = ?::uuid", T.minusDays(4), o);
		won(rep2Token, customer(rep2Token, "Badge Won Tel", "DE"), "3");

		JsonNode m = api(200, "GET", "/api/me/badges", null, managerToken);
		assertThat(m.get("teamOverdueFollowUps").asInt()).isEqualTo(2); // q1 (11-05) and o; q3 is due today, not overdue
		assertThat(m.get("teamAwaitingConfirmation").asInt()).isEqualTo(1);
		assertThat(m.get("pendingApprovals").asInt()).isZero();
		assertThat(m.get("dueFollowUps").asInt()).isZero(); // the manager has no quotes of his own

		JsonNode r = api(200, "GET", "/api/me/badges", null, rep1Token);
		assertThat(r.get("dueFollowUps").asInt()).isEqualTo(2);
		assertThat(r.get("teamOverdueFollowUps").isNull()).isTrue();
		assertThat(r.get("teamAwaitingConfirmation").isNull()).isTrue();
	}

	// --------------------------------------------------------------------------------------- BE-05

	private List<String> names(String query, String token) throws Exception {
		List<String> names = new ArrayList<>();
		api(200, "GET", "/api/customers" + query, null, token).forEach(n -> names.add(n.get("name").asString()));
		return names;
	}

	/** Customers: Alfa (DE, distributor, 2 open quotes), Celik (TR, won 20 t), Cem (rep2, FR, old quote), Delta (rep2, DE). */
	private void customerFixture() throws Exception {
		// The base fixture already created customers for rep1 with quotes; start from a clean slate.
		jdbc.update("delete from quote_activity");
		jdbc.update("delete from quote_line");
		jdbc.update("delete from quote");
		jdbc.update("delete from customer");
		String a = customer(rep1Token, "Alfa GmbH", "DE");
		String c = customer(rep1Token, "Çelik Ltd", "TR");
		String m = customer(rep2Token, "Cem SA", "FR");
		customer(rep2Token, "Delta", "DE");
		jdbc.update("update customer set segment = 'DISTRIBUTOR' where id = ?::uuid", a);
		for (String[] q : new String[][] { { "5", "2026-11-05" }, { "6", "2026-11-03" } }) {
			String id = sentQuote(rep1Token, a, q[0], "900").get("id").asString();
			jdbc.update("update quote set sent_at = ? where id = ?::uuid", LocalDate.parse(q[1]), id);
		}
		String won = sentQuote(rep1Token, c, "20", "900").get("id").asString();
		followUp(rep1Token, won, followUp("ACCEPTED", null));
		jdbc.update("update quote set sent_at = '2026-09-25', won_at = '2026-10-01' where id = ?::uuid", won);
		String old = sentQuote(rep2Token, m, "8", "900").get("id").asString();
		jdbc.update("update quote set sent_at = '2026-04-01' where id = ?::uuid", old);
	}

	@Test
	void customerListCarriesQuoteStatistics() throws Exception {
		customerFixture();
		JsonNode all = api(200, "GET", "/api/customers", null, managerToken);
		assertThat(names("", managerToken)).containsExactly("Alfa GmbH", "Cem SA", "Çelik Ltd", "Delta");
		JsonNode alfaRow = all.get(0);
		assertThat(alfaRow.get("openQuoteCount").asInt()).isEqualTo(2);
		assertThat(alfaRow.get("lastQuoteAt").asString()).isEqualTo("2026-11-05");
		assertThat(alfaRow.get("lastWonAt").isNull()).isTrue();
		assertThat(alfaRow.get("wonTons12m").asString()).isEqualTo("0.000");
		assertThat(alfaRow.get("wonTons12mIncomplete").asBoolean()).isFalse();
		JsonNode celikRow = all.get(2);
		assertThat(celikRow.get("openQuoteCount").asInt()).isZero();
		assertThat(celikRow.get("lastQuoteAt").asString()).isEqualTo("2026-09-25");
		assertThat(celikRow.get("lastWonAt").asString()).isEqualTo("2026-10-01");
		assertThat(celikRow.get("wonTons12m").asString()).isEqualTo("20.000");
		JsonNode deltaRow = all.get(3);
		assertThat(deltaRow.get("openQuoteCount").asInt()).isZero();
		assertThat(deltaRow.get("lastQuoteAt").isNull()).isTrue();
		// The detail endpoint carries the same statistics as the list row (the customer page shows them in its header).
		JsonNode alfa = api(200, "GET", "/api/customers/" + alfaRow.get("id").asString(), null, managerToken);
		assertThat(alfa.get("openQuoteCount").asInt()).isEqualTo(2);
		assertThat(alfa.get("lastQuoteAt").asString()).isEqualTo("2026-11-05");
		JsonNode celik = api(200, "GET", "/api/customers/" + celikRow.get("id").asString(), null, managerToken);
		assertThat(celik.get("lastWonAt").asString()).isEqualTo("2026-10-01");
		assertThat(celik.get("wonTons12m").asString()).isEqualTo("20.000");
	}

	@Test
	void customerListFiltersByCountrySegmentOwnerOpenQuotesAndLastQuote() throws Exception {
		customerFixture();
		assertThat(names("?countryCode=de", managerToken)).containsExactly("Alfa GmbH", "Delta");
		assertThat(names("?segment=DISTRIBUTOR", managerToken)).containsExactly("Alfa GmbH");
		assertThat(names("?ownerId=" + rep2.getId(), managerToken)).containsExactly("Cem SA", "Delta");
		// A rep's ownerId filter is ignored: still only own customers.
		assertThat(names("?ownerId=" + rep2.getId(), rep1Token)).containsExactly("Alfa GmbH", "Çelik Ltd");
		assertThat(names("?openQuotes=true", managerToken)).containsExactly("Alfa GmbH", "Cem SA");
		assertThat(names("?openQuotes=false", managerToken)).containsExactly("Çelik Ltd", "Delta");
		assertThat(names("?lastQuote=D30", managerToken)).containsExactly("Alfa GmbH");
		assertThat(names("?lastQuote=D90", managerToken)).containsExactly("Alfa GmbH", "Çelik Ltd");
		assertThat(names("?lastQuote=OVER_180", managerToken)).containsExactly("Cem SA");
		assertThat(names("?lastQuote=NEVER", managerToken)).containsExactly("Delta");
		assertThat(names("?countryCode=DE&openQuotes=false", managerToken)).containsExactly("Delta");
		api(400, "GET", "/api/customers?lastQuote=D45", null, managerToken);
		api(400, "GET", "/api/customers?segment=NOPE", null, managerToken);
	}

	@Test
	void customerListSortsByTheBusinessColumns() throws Exception {
		customerFixture();
		assertThat(names("?sort=name&dir=desc", managerToken)).containsExactly("Delta", "Çelik Ltd", "Cem SA", "Alfa GmbH");
		assertThat(names("?sort=country", managerToken)).containsExactly("Alfa GmbH", "Delta", "Cem SA", "Çelik Ltd");
		assertThat(names("?sort=lastQuoteAt&dir=desc", managerToken))
				.containsExactly("Alfa GmbH", "Çelik Ltd", "Cem SA", "Delta"); // Delta has none: last
		assertThat(names("?sort=lastQuoteAt", managerToken)).containsExactly("Cem SA", "Çelik Ltd", "Alfa GmbH", "Delta");
		assertThat(names("?sort=lastWonAt&dir=desc", managerToken)).containsExactly("Çelik Ltd", "Alfa GmbH", "Cem SA", "Delta");
		assertThat(names("?sort=openQuoteCount&dir=desc", managerToken))
				.containsExactly("Alfa GmbH", "Cem SA", "Çelik Ltd", "Delta");
		assertThat(names("?sort=wonTons12m&dir=desc", managerToken)).containsExactly("Çelik Ltd", "Alfa GmbH", "Cem SA", "Delta");
		JsonNode bad = api(400, "GET", "/api/customers?sort=revenue", null, managerToken);
		assertThat(bad.get("details").get("fields").has("sort")).isTrue();
		assertThat(api(400, "GET", "/api/customers?dir=up", null, managerToken).get("details").get("fields").has("dir")).isTrue();
	}

	@Test
	void searchResultsArePagedWithoutAnArtificialCap() throws Exception {
		customerFixture();
		for (int i = 0; i < 25; i++) {
			customer(rep1Token, "Steel Trader " + (char) ('a' + i), "DE");
		}
		assertThat(names("?q=steel", rep1Token)).hasSize(25);
		assertThat(names("?q=steel&size=10&page=2", rep1Token)).hasSize(5);
		assertThat(names("?q=steel&size=10&page=3", rep1Token)).isEmpty();
		assertThat(names("?q=steel&size=10&sort=name&dir=desc", rep1Token).get(0)).isEqualTo("Steel Trader y");
	}

	@Test
	void filterOptionsListTheCountriesAndSegmentsOfTheVisibleCustomers() throws Exception {
		customerFixture();
		JsonNode manager = api(200, "GET", "/api/customers/filter-options", null, managerToken);
		assertThat(manager.get("countries").toString()).isEqualTo("[\"DE\",\"FR\",\"TR\"]");
		assertThat(manager.get("segments").toString()).isEqualTo("[\"DISTRIBUTOR\"]");
		JsonNode rep = api(200, "GET", "/api/customers/filter-options", null, rep1Token);
		assertThat(rep.get("countries").toString()).isEqualTo("[\"DE\",\"TR\"]");
		JsonNode otherRep = api(200, "GET", "/api/customers/filter-options", null, rep2Token);
		assertThat(otherRep.get("countries").toString()).isEqualTo("[\"DE\",\"FR\"]");
		assertThat(otherRep.get("segments")).isEmpty();
	}
}
