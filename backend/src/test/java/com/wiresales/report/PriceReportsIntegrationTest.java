package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * R21 Price discipline, R22 Price map and the last-prices panel. List price: GALVANIZED_WIRE USD 1000/t, floor 970.
 *
 * <pre>
 * rep1 (DE): A 1000 won | B 980 sent | C 950 (below floor, approved) lost
 * rep2 (DE): D 1100 sent | F 1200 sent
 * manager (DE): E 900 sent (below floor, no approval needed)
 * </pre>
 */
class PriceReportsIntegrationTest extends AbstractReportIntegrationTest {

	private static final String NOV = "from=2026-11-01&to=2026-11-30";
	String de1;
	String de2;
	String deBoss;

	@BeforeEach
	void fixture() throws Exception {
		api(201, "POST", "/api/pricing/base",
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1000"), managerToken);
		de1 = customer(rep1Token, "Price DE 1", "DE");
		de2 = customer(rep2Token, "Price DE 2", "DE");
		deBoss = customer(managerToken, "Price DE Boss", "DE");
		String a = sent(rep1Token, de1, "USD", "10", "1000", LocalDate.of(2026, 11, 2));
		won(rep1Token, a, LocalDate.of(2026, 11, 4), null);
		sent(rep1Token, de1, "USD", "10", "980", LocalDate.of(2026, 11, 3));
		String c = createDraft(rep1Token, draftWith(de1, "currency", "USD", line("TON", "10", "950", null))).get("id").asString();
		String approval = api(201, "POST", "/api/quotes/" + c + "/price-approval", Map.of("reason", "Competitor"), rep1Token)
				.get("id").asString();
		api(200, "POST", "/api/price-approvals/" + approval + "/approve", Map.of(), managerToken);
		send(rep1Token, c, Map.of());
		jdbc.update("update quote set sent_at = ? where id = ?::uuid", LocalDate.of(2026, 11, 4), c);
		lost(rep1Token, c, "PRICE", LocalDate.of(2026, 11, 6));
		sent(rep2Token, de2, "USD", "10", "1100", LocalDate.of(2026, 11, 5));
		sent(rep2Token, de2, "USD", "10", "1200", LocalDate.of(2026, 11, 5));
		sent(managerToken, deBoss, "USD", "10", "900", LocalDate.of(2026, 11, 5));
	}

	// ------------------------------------------------------------------------- R21

	@Test
	void priceDisciplineReportsDiscountsBelowFloorApprovalsAndWinRates() throws Exception {
		JsonNode r = report("price-discipline", NOV, managerToken);
		JsonNode all = r.get("overall");
		assertThat(all.get("lines").asInt()).isEqualTo(6);
		// Discounts: -20, -10, 0, 2, 5, 10 percent
		assertThat(all.get("medianDiscountPct").asString()).isEqualTo("1.00");
		assertThat(all.get("p80DiscountPct").asString()).isEqualTo("5.00");
		assertThat(all.get("belowFloor").get("approved").asInt()).isEqualTo(1);
		assertThat(all.get("belowFloor").get("notRequired").asInt()).isEqualTo(1);
		assertThat(all.get("discounted").get("decided").asInt()).isEqualTo(1); // C (lost)
		assertThat(all.get("discounted").get("won").asInt()).isEqualTo(0);
		assertThat(all.get("notDiscounted").get("decided").asInt()).isEqualTo(1); // A (won)
		assertThat(all.get("notDiscounted").get("won").asInt()).isEqualTo(1);
		assertThat(all.get("discounted").get("winRate").isNull()).isTrue(); // fewer than 5 decided lines
		assertThat(all.get("quotesWithPriceListChanged").asInt()).isEqualTo(0);

		JsonNode rep1Row = repRow(r.get("reps"), rep1.getId().toString());
		assertThat(rep1Row.get("figures").get("lines").asInt()).isEqualTo(3);
		assertThat(rep1Row.get("figures").get("medianDiscountPct").asString()).isEqualTo("2.00");
		assertThat(rep1Row.get("figures").get("belowFloor").get("approved").asInt()).isEqualTo(1);
		JsonNode rep2Row = repRow(r.get("reps"), rep2.getId().toString());
		assertThat(rep2Row.get("figures").get("medianDiscountPct").asString()).isEqualTo("-15.00");
		assertThat(r.get("categories")).hasSize(1);
		assertThat(r.get("countries").get(0).get("key").asString()).isEqualTo("DE");
	}

	@Test
	void priceDisciplineIsForManagersOnly() throws Exception {
		api(403, "GET", "/api/reports/price-discipline?" + NOV, null, rep1Token);
		api(400, "GET", "/api/reports/price-discipline?" + NOV + "&granularity=WEEK", null, managerToken);
	}

	// ------------------------------------------------------------------------- R22

	@Test
	void priceMapGivesMedianRangeIqrAndSpreadFlagPerGroup() throws Exception {
		JsonNode r = report("price-map", NOV, managerToken);
		JsonNode groups = r.get("buckets").get(0).get("groups");
		assertThat(groups).hasSize(1);
		JsonNode g = groups.get(0);
		assertThat(g.get("category").asString()).isEqualTo("GALVANIZED_WIRE");
		assertThat(g.get("country").asString()).isEqualTo("DE");
		assertThat(g.get("currency").asString()).isEqualTo("USD");
		assertThat(g.get("incotermGroup").asString()).isEqualTo("FREIGHT_EXCLUDED");
		assertThat(g.get("diameterBand").asString()).isEqualTo("UNKNOWN");
		JsonNode q = g.get("quoted");
		assertThat(q.get("n").asInt()).isEqualTo(6);
		assertThat(q.get("median").asString()).isEqualTo("990.00"); // 900 950 980 1000 1100 1200
		assertThat(q.get("min").asString()).isEqualTo("900.00");
		assertThat(q.get("max").asString()).isEqualTo("1200.00");
		assertThat(q.get("iqr").asString()).isEqualTo("117.50");
		assertThat(q.get("spreadFlag").asBoolean()).isTrue(); // (1200-900)/990 = 30% > 8%
		assertThat(g.get("won").get("n").asInt()).isEqualTo(1);
		assertThat(g.get("won").get("median").asString()).isEqualTo("1000.00");
		assertThat(g.get("won").get("spreadFlag").asBoolean()).isFalse(); // one line
	}

	@Test
	void aRepSeesOwnLinesAndTheAnonymisedGroupMedian() throws Exception {
		JsonNode g = report("price-map", NOV, rep1Token).get("buckets").get(0).get("groups").get(0);
		assertThat(g.get("quoted").get("n").asInt()).isEqualTo(3); // own lines only
		assertThat(g.get("quoted").get("median").asString()).isEqualTo("980.00");
		assertThat(g.get("groupMedianQuoted").asString()).isEqualTo("990.00"); // every rep
		// Rep 2 has no won line in the group.
		JsonNode g2 = report("price-map", NOV, rep2Token).get("buckets").get(0).get("groups").get(0);
		assertThat(g2.get("quoted").get("n").asInt()).isEqualTo(2);
		assertThat(g2.get("won").isNull()).isTrue();
		assertThat(g2.get("groupMedianWon").asString()).isEqualTo("1000.00");
	}

	@Test
	void priceMapSupportsQuartersAndRejectsWeeks() throws Exception {
		JsonNode r = report("price-map", "from=2026-10-01&to=2026-12-31&granularity=QUARTER", managerToken);
		assertThat(r.get("buckets")).hasSize(1);
		assertThat(r.get("buckets").get(0).get("groups")).hasSize(1);
		api(400, "GET", "/api/reports/price-map?" + NOV + "&granularity=WEEK", null, managerToken);
	}

	// ------------------------------------------------------------------ last prices panel

	@Test
	void lastPricesPanelListsPricesAndTheCountryMedianWithoutOtherRepsQuotes() throws Exception {
		// A target price on a counter offer for rep1's first quote.
		String id = sent(rep1Token, de1, "USD", "10", "990", LocalDate.of(2026, 11, 6));
		JsonNode detail = api(200, "GET", "/api/quotes/" + id, null, rep1Token);
		Map<String, Object> counter = followUp("COUNTER_OFFER", "2026-11-12");
		counter.put("targetPrices", List.of(Map.of("quoteLineId", detail.get("lines").get(0).get("id").asString(),
				"targetPrice", "940")));
		followUp(rep1Token, id, counter);

		JsonNode h = api(200, "GET", "/api/quotes/price-history?customerId=" + de1 + "&category=GALVANIZED_WIRE", null, rep1Token);
		assertThat(h.get("quoted")).hasSize(3);
		assertThat(h.get("quoted").get(0).get("pricePerTon").asString()).isEqualTo("990.00"); // newest first
		assertThat(h.get("won")).hasSize(1);
		assertThat(h.get("won").get(0).get("pricePerTon").asString()).isEqualTo("1000.00");
		assertThat(h.get("target")).hasSize(1);
		assertThat(h.get("target").get(0).get("pricePerTon").asString()).isEqualTo("940.00");
		assertThat(h.get("countryMedians")).hasSize(1);
		assertThat(h.get("countryMedians").get(0).get("incotermGroup").asString()).isEqualTo("FREIGHT_EXCLUDED");
		assertThat(h.get("countryMedians").get(0).get("n").asInt()).isEqualTo(7); // all reps, last 90 days

		// Rep 2: own customer shows no rep1 quotes but the same median; rep1's customer is invisible.
		JsonNode h2 = api(200, "GET", "/api/quotes/price-history?customerId=" + de2 + "&category=GALVANIZED_WIRE", null, rep2Token);
		assertThat(h2.get("quoted")).hasSize(2);
		assertThat(h2.get("countryMedians").get(0).get("n").asInt()).isEqualTo(7);
		api(404, "GET", "/api/quotes/price-history?customerId=" + de1 + "&category=GALVANIZED_WIRE", null, rep2Token);
		// A manager sees all quotes of the customer; another category has none.
		assertThat(api(200, "GET", "/api/quotes/price-history?customerId=" + de1 + "&category=GALVANIZED_WIRE", null,
				managerToken).get("quoted")).hasSize(3);
		assertThat(api(200, "GET", "/api/quotes/price-history?customerId=" + de1 + "&category=WELDED_MESH_PANEL", null,
				rep1Token).get("quoted")).isEmpty();
	}
}
