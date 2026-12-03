package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * R3 Won, R4 Missed and R1 Rep performance on one small fixture (November 2026, today = 11-09).
 *
 * <pre>
 * rep1 (DE/FR customers, GALVANIZED_WIRE):
 *   W1 10 t USD 9000 won 11-02 (sent 11-01) | W2 10 t USD 10000, partial: 6 t USD 6000 won 11-03 (sent 10-30)
 *   W3 5 t EUR 4000 FR won 11-10 (sent 11-02)
 *   L1 PRICE lost 11-05 | L2 PRICE_WITHDRAWN_OUR_SIDE lost 11-06 | L3 EXPIRED 11-07, no follow-up
 *   L4 PRICE lost 11-08 and re-quoted (a duplicate that was sent)
 * rep2 (FR): W4 20 t USD 14000 won 11-04 | L5 EXPIRED 11-07, no follow-up
 * </pre>
 */
class SalesReportsIntegrationTest extends AbstractReportIntegrationTest {

	private static final String NOV = "from=2026-11-01&to=2026-11-30";
	private static final LocalDate D1 = LocalDate.of(2026, 11, 1);

	String w1;
	String w2;
	String w3;
	String w4;
	String l4Copy;

	@BeforeEach
	void fixture() throws Exception {
		String de = customer(rep1Token, "German Buyer", "DE");
		String fr = customer(rep1Token, "French Buyer", "FR");
		String frRep2 = customer(rep2Token, "Another French Buyer", "FR");

		w1 = sent(rep1Token, de, "USD", "10", "900", D1);
		won(rep1Token, w1, LocalDate.of(2026, 11, 2), null);
		w2 = sent(rep1Token, de, "USD", "10", "1000", LocalDate.of(2026, 10, 30));
		won(rep1Token, w2, LocalDate.of(2026, 11, 3), "6");
		w3 = sent(rep1Token, fr, "EUR", "5", "800", LocalDate.of(2026, 11, 2));
		won(rep1Token, w3, LocalDate.of(2026, 11, 10), null);

		String l1 = sent(rep1Token, de, "USD", "10", "900", LocalDate.of(2026, 11, 4));
		lost(rep1Token, l1, "PRICE", LocalDate.of(2026, 11, 5));
		String l2 = sent(rep1Token, de, "USD", "10", "900", TODAY);
		lost(rep1Token, l2, "PRICE_WITHDRAWN_OUR_SIDE", LocalDate.of(2026, 11, 6));
		String l3 = sent(rep1Token, de, "USD", "10", "900", D1);
		expire(l3, LocalDate.of(2026, 11, 7));
		String l4 = sent(rep1Token, de, "USD", "10", "900", TODAY);
		lost(rep1Token, l4, "PRICE", LocalDate.of(2026, 11, 8));
		l4Copy = api(201, "POST", "/api/quotes/" + l4 + "/duplicate", null, rep1Token).get("id").asString();
		send(rep1Token, l4Copy, java.util.Map.of());

		w4 = sent(rep2Token, frRep2, "USD", "20", "700", D1);
		won(rep2Token, w4, LocalDate.of(2026, 11, 4), null);
		String l5 = sent(rep2Token, frRep2, "USD", "10", "900", D1);
		expire(l5, LocalDate.of(2026, 11, 7));
	}

	// -------------------------------------------------------------------- R3

	@Test
	void wonReportSummaryBucketsCountriesAndPricePerTon() throws Exception {
		JsonNode r = report("won", NOV + "&granularity=WEEK", managerToken);
		JsonNode s = r.get("summary");
		assertThat(s.get("won").get("count").asInt()).isEqualTo(4);
		assertThat(s.get("won").get("tons").get("tons").asString()).isEqualTo("41.000");
		assertThat(s.get("won").get("tons").get("incomplete").asInt()).isZero();
		assertThat(money(s.get("won").get("value"), "USD")).isEqualTo("29000.00");
		assertThat(money(s.get("won").get("value"), "EUR")).isEqualTo("4000.00");
		// Partial win: one quote, shortfall is reported apart (4 t, USD 4000).
		assertThat(s.get("partialWinCount").asInt()).isEqualTo(1);
		assertThat(s.get("partialShortfall").get("tons").get("tons").asString()).isEqualTo("4.000");
		assertThat(money(s.get("partialShortfall").get("value"), "USD")).isEqualTo("4000.00");

		// Weeks: Oct 26 (empty), Nov 2 (W1, W2, W4), Nov 9 (W3) ... every bucket of the period is present.
		JsonNode buckets = r.get("buckets");
		assertThat(buckets.size()).isEqualTo(6);
		assertThat(buckets.get(0).get("bucketStart").asString()).isEqualTo("2026-10-26");
		assertThat(buckets.get(0).get("figures").get("count").asInt()).isZero();
		assertThat(buckets.get(1).get("bucketStart").asString()).isEqualTo("2026-11-02");
		assertThat(buckets.get(1).get("figures").get("count").asInt()).isEqualTo(3);
		assertThat(money(buckets.get(1).get("figures").get("value"), "USD")).isEqualTo("29000.00");
		assertThat(buckets.get(2).get("figures").get("count").asInt()).isEqualTo(1);

		JsonNode countries = r.get("countries");
		assertThat(countries.get(0).get("country").asString()).isEqualTo("DE");
		assertThat(countries.get(0).get("figures").get("count").asInt()).isEqualTo(2);
		assertThat(countries.get(1).get("country").asString()).isEqualTo("FR");
		assertThat(money(countries.get(1).get("figures").get("value"), "EUR")).isEqualTo("4000.00");

		// Price per ton per category x currency, never blended: USD (9000+6000+14000)/36 t, EUR 4000/5 t.
		JsonNode prices = r.get("pricePerTon");
		assertThat(prices.size()).isEqualTo(2);
		assertThat(prices.get(0).get("currency").asString()).isEqualTo("EUR");
		assertThat(prices.get(0).get("pricePerTon").asString()).isEqualTo("800.00");
		assertThat(prices.get(1).get("pricePerTon").asString()).isEqualTo("805.56");
		assertThat(prices.get(1).get("n").asInt()).isEqualTo(3);
	}

	@Test
	void wonListIsPagedNewestFirstAndFilterable() throws Exception {
		JsonNode r = report("won", NOV + "&size=3", managerToken);
		JsonNode list = r.get("list");
		assertThat(list.get("totalItems").asInt()).isEqualTo(4);
		assertThat(list.get("items").size()).isEqualTo(3);
		assertThat(ids(list.get("items"), "quoteId")).containsExactly(w3, w4, w2);
		JsonNode first = list.get("items").get(0);
		assertThat(first.get("wonAt").asString()).isEqualTo("2026-11-10");
		assertThat(first.get("incoterm").asString()).isEqualTo("FOB");
		assertThat(first.get("namedPlace").asString()).isEqualTo("Izmir");
		assertThat(first.get("rep").asString()).isEqualTo("Can Rep");
		assertThat(report("won", NOV + "&size=3&page=1", managerToken).get("list").get("items").size()).isEqualTo(1);

		JsonNode partial = report("won", NOV + "&partialOnly=true", managerToken);
		assertThat(ids(partial.get("list").get("items"), "quoteId")).containsExactly(w2);
		assertThat(partial.get("list").get("items").get(0).get("partial").asBoolean()).isTrue();
		assertThat(partial.get("list").get("items").get(0).get("wonTons").asString()).isEqualTo("6.000");
		assertThat(partial.get("summary").get("won").get("count").asInt()).isEqualTo(1);

		assertThat(report("won", NOV + "&currency=EUR", managerToken).get("summary").get("won").get("count").asInt())
				.isEqualTo(1);
		assertThat(report("won", NOV + "&country=FR", managerToken).get("summary").get("won").get("count").asInt())
				.isEqualTo(2);
		assertThat(report("won", NOV + "&repId=" + rep2.getId(), managerToken).get("summary").get("won").get("count")
				.asInt()).isEqualTo(1);
		// Outside the period nothing is found.
		assertThat(report("won", "from=2026-12-01&to=2026-12-31", managerToken).get("list").get("totalItems").asInt())
				.isZero();
	}

	@Test
	void incompleteTonsAreCountedNotHidden() throws Exception {
		String c = customer(rep1Token, "Roll Buyer", "DE");
		String id = createDraft(rep1Token, draftWith(c, "currency", "USD", line("ROLL", "100", "50", null))).get("id")
				.asString();
		send(rep1Token, id, java.util.Map.of());
		won(rep1Token, id, LocalDate.of(2026, 11, 5), null);
		JsonNode s = report("won", NOV + "&repId=" + rep1.getId(), managerToken).get("summary").get("won");
		assertThat(s.get("count").asInt()).isEqualTo(4);
		assertThat(s.get("tons").get("incomplete").asInt()).isEqualTo(1);
		assertThat(s.get("tons").get("tons").asString()).isEqualTo("21.000");
		assertThat(money(s.get("value"), "USD")).isEqualTo("20000.00");
	}

	// -------------------------------------------------------------------- R4

	@Test
	void missedReportSplitsLostExpiredAndLeavesRequotedApart() throws Exception {
		JsonNode r = report("missed", NOV + "&granularity=MONTH", managerToken);
		JsonNode s = r.get("summary");
		// L1, L2, L3, L5 count; L4 is re-quoted.
		assertThat(s.get("missed").get("count").asInt()).isEqualTo(4);
		assertThat(s.get("lost").get("count").asInt()).isEqualTo(2);
		assertThat(s.get("expired").get("count").asInt()).isEqualTo(2);
		assertThat(s.get("requoted").asInt()).isEqualTo(1);
		assertThat(s.get("ourSide").asInt()).isEqualTo(1);
		assertThat(s.get("expiredNotClosed").asInt()).isEqualTo(2);
		assertThat(s.get("recoverable").asInt()).isEqualTo(2);
		assertThat(s.get("withoutFollowUp").asInt()).isEqualTo(2);
		assertThat(money(s.get("missed").get("value"), "USD")).isEqualTo("36000.00");
		assertThat(s.get("missed").get("tons").get("tons").asString()).isEqualTo("40.000");

		assertThat(r.get("buckets").size()).isEqualTo(1);
		assertThat(r.get("buckets").get(0).get("lost").asInt()).isEqualTo(2);

		JsonNode reasons = r.get("reasons");
		assertThat(reasons.size()).isEqualTo(3);
		assertThat(reasons.get(0).get("reason").asString()).isEqualTo("NO_REASON_YET");
		assertThat(reasons.get(0).get("count").asInt()).isEqualTo(2);
		boolean ourSideFlagged = false;
		for (JsonNode reason : reasons) {
			if (reason.get("reason").asString().equals("PRICE_WITHDRAWN_OUR_SIDE")) {
				ourSideFlagged = reason.get("ourSide").asBoolean();
			}
			if (reason.get("reason").asString().equals("PRICE")) {
				assertThat(reason.get("count").asInt()).isEqualTo(1);
				assertThat(reason.get("ourSide").asBoolean()).isFalse();
			}
		}
		assertThat(ourSideFlagged).isTrue();

		// The list shows every missed quote, the re-quoted one flagged.
		JsonNode items = r.get("list").get("items");
		assertThat(r.get("list").get("totalItems").asInt()).isEqualTo(5);
		assertThat(items.get(0).get("missedAt").asString()).isEqualTo("2026-11-08");
		assertThat(items.get(0).get("requoted").asBoolean()).isTrue();
		assertThat(items.get(0).get("reason").asString()).isEqualTo("PRICE");
	}

	@Test
	void missedFiltersAndScope() throws Exception {
		assertThat(report("missed", NOV + "&status=EXPIRED", managerToken).get("summary").get("missed").get("count")
				.asInt()).isEqualTo(2);
		assertThat(report("missed", NOV + "&reason=PRICE_WITHDRAWN_OUR_SIDE", managerToken).get("summary").get("missed")
				.get("count").asInt()).isEqualTo(1);
		assertThat(report("missed", NOV + "&repId=" + rep2.getId(), managerToken).get("summary").get("missed")
				.get("count").asInt()).isEqualTo(1);
		api(400, "GET", "/api/reports/missed?" + NOV + "&status=WON", null, managerToken);

		JsonNode mine = report("missed", NOV, rep1Token).get("summary");
		assertThat(mine.get("missed").get("count").asInt()).isEqualTo(3);
		assertThat(mine.get("requoted").asInt()).isEqualTo(1);
		assertThat(api(403, "GET", "/api/reports/missed?repId=" + rep2.getId(), null, rep1Token).get("code").asString())
				.isEqualTo("FORBIDDEN");
	}

	@Test
	void anExpiredQuoteLaterLostCountsOnceAtItsExpiredDate() throws Exception {
		String c = customer(rep1Token, "Late Buyer", "IT");
		String id = sent(rep1Token, c, "USD", "10", "900", D1);
		expire(id, LocalDate.of(2026, 11, 20));
		api(200, "POST", "/api/quotes/" + id + "/close-lost", java.util.Map.of("lostReason", "CAPACITY_DECLINED"),
				rep1Token);
		JsonNode s = report("missed", "from=2026-11-15&to=2026-11-30&repId=" + rep1.getId(), managerToken).get("summary");
		assertThat(s.get("missed").get("count").asInt()).isEqualTo(1);
		assertThat(s.get("lost").get("count").asInt()).isEqualTo(1);
		assertThat(s.get("ourSide").asInt()).isEqualTo(1);
		assertThat(s.get("expiredNotClosed").asInt()).isZero();
	}

	// -------------------------------------------------------------------- R1

	@Test
	void repPerformanceOverallRowAndRates() throws Exception {
		JsonNode r = report("rep-performance", NOV + "&granularity=MONTH", managerToken);
		assertThat(r.get("reps").size()).isEqualTo(2);
		JsonNode row = repRow(r.get("reps"), rep1.getId().toString());
		JsonNode o = row.get("overall");

		// Sent in November: W1, W3, L1..L4, the L4 copy = 7 (W2 was sent in October).
		assertThat(o.get("sent").get("count").asInt()).isEqualTo(7);
		assertThat(money(o.get("sent").get("value"), "EUR")).isEqualTo("4000.00");
		assertThat(money(o.get("sent").get("value"), "USD")).isEqualTo("54000.00");
		assertThat(o.get("followUpsLogged").asInt()).isEqualTo(6);
		assertThat(o.get("won").get("count").asInt()).isEqualTo(3);
		assertThat(o.get("won").get("tons").get("tons").asString()).isEqualTo("21.000");
		assertThat(o.get("missed").get("missed").get("count").asInt()).isEqualTo(3);
		assertThat(o.get("missed").get("lost").get("count").asInt()).isEqualTo(2);
		assertThat(o.get("missed").get("expired").get("count").asInt()).isEqualTo(1);
		assertThat(o.get("missed").get("requoted").asInt()).isEqualTo(1);

		// Decided = 3 won + L1 (lost) + L3 (expired); L2 is our side, L4 is re-quoted.
		JsonNode rates = o.get("rates");
		assertThat(rates.get("decided").asInt()).isEqualTo(5);
		assertThat(rates.get("winRate").asString()).isEqualTo("0.6000");
		// Without expired only 4 quotes are decided: under 5, so null.
		assertThat(rates.get("winRateExclExpired").isNull()).isTrue();
		// Tons: 21 won of 45 t decided (all complete).
		assertThat(rates.get("tonsWinRate").asString()).isEqualTo("0.4667");
		assertThat(rates.get("tonsWinRateRaw").asString()).isEqualTo("0.4667");
		assertThat(rates.get("medianDaysToWin").asString()).isEqualTo("4.0");
		assertThat(rates.get("medianDaysToWinN").asInt()).isEqualTo(3);
		assertThat(row.get("pricePerTon").size()).isEqualTo(2);

		// One MONTH bucket carries the same rates.
		assertThat(row.get("buckets").size()).isEqualTo(1);
		assertThat(row.get("buckets").get(0).get("metrics").get("rates").get("winRate").asString()).isEqualTo("0.6000");

		// rep2: 1 won, 1 expired: only 2 decided, so no win rate.
		JsonNode o2 = repRow(r.get("reps"), rep2.getId().toString()).get("overall");
		assertThat(o2.get("won").get("count").asInt()).isEqualTo(1);
		assertThat(o2.get("rates").get("decided").asInt()).isEqualTo(2);
		assertThat(o2.get("rates").get("winRate").isNull()).isTrue();
	}

	@Test
	void weeklyBucketsHaveNoRatesAndDayIsNotAllowed() throws Exception {
		JsonNode r = report("rep-performance", NOV + "&granularity=WEEK&repId=" + rep1.getId(), managerToken);
		JsonNode row = r.get("reps").get(0);
		assertThat(r.get("reps").size()).isEqualTo(1);
		assertThat(row.get("overall").get("rates").get("winRate").asString()).isEqualTo("0.6000");
		for (JsonNode b : row.get("buckets")) {
			assertThat(b.get("metrics").get("rates").isNull()).isTrue();
		}
		assertThat(row.get("buckets").get(1).get("metrics").get("won").get("count").asInt()).isEqualTo(2);
		api(400, "GET", "/api/reports/rep-performance?granularity=DAY", null, managerToken);
	}

	@Test
	void repPerformanceScopeAndInactiveReps() throws Exception {
		JsonNode mine = report("rep-performance", NOV, rep1Token);
		assertThat(mine.get("reps").size()).isEqualTo(1);
		assertThat(mine.get("reps").get(0).get("repId").asString()).isEqualTo(rep1.getId().toString());
		api(403, "GET", "/api/reports/rep-performance?repId=" + rep2.getId(), null, rep1Token);
		report("rep-performance", "repId=" + rep1.getId(), rep1Token);

		// An inactive rep keeps their history in the manager's view.
		jdbc.update("update app_user set active = false where id = ?", rep2.getId());
		JsonNode all = report("rep-performance", NOV, managerToken);
		JsonNode row = repRow(all.get("reps"), rep2.getId().toString());
		assertThat(row.get("active").asBoolean()).isFalse();
		assertThat(row.get("overall").get("won").get("count").asInt()).isEqualTo(1);
		assertThat(report("won", NOV + "&repId=" + rep2.getId(), managerToken).get("summary").get("won").get("count")
				.asInt()).isEqualTo(1);
	}

	// ------------------------------------------------------------- period rules

	@Test
	void periodAndGranularityValidation() throws Exception {
		api(400, "GET", "/api/reports/won?from=2025-01-01&to=2026-11-30&granularity=DAY", null, managerToken);
		api(400, "GET", "/api/reports/won?from=2026-11-30&to=2026-11-01", null, managerToken);
		api(400, "GET", "/api/reports/won?granularity=HOUR", null, managerToken);
		api(400, "GET", "/api/reports/follow-up?granularity=YEAR", null, managerToken);
		api(400, "GET", "/api/reports/won?size=0", null, managerToken);
		api(401, "GET", "/api/reports/won", null, null);
		// A year of weeks is fine, and the default period is the current Istanbul month.
		assertThat(report("won", "from=2026-01-01&to=2026-12-31&granularity=WEEK", managerToken).get("buckets").size())
				.isEqualTo(53);
		JsonNode def = report("won", "", managerToken);
		assertThat(def.get("period").get("from").asString()).isEqualTo("2026-11-01");
		assertThat(def.get("period").get("to").asString()).isEqualTo("2026-11-30");
		assertThat(def.get("buckets").size()).isEqualTo(30);
	}

	private static List<String> ids(JsonNode array, String field) {
		return array.valueStream().map(n -> n.get(field).asString()).toList();
	}
}
