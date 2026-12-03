package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.quote.AbstractQuoteIntegrationTest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** R2 Open pipeline: scope, per-currency values, exclusions, tons rule, date counters, buckets, filters. */
class OpenPipelineReportIntegrationTest extends AbstractQuoteIntegrationTest {

	private static final String URL = "/api/reports/open-pipeline";

	private JsonNode report(String token) throws Exception {
		return api(200, "GET", URL, null, token);
	}

	private JsonNode report(String token, String query) throws Exception {
		return api(200, "GET", URL + "?" + query, null, token);
	}

	/** A SENT one-line TON quote in the given currency and category, owned by the token's user. */
	private String sent(String token, String customerId, String currency, String category, String tons, String price)
			throws Exception {
		Map<String, Object> l = line("TON", tons, price, null);
		l.put("productCategory", category);
		String id = createDraft(token, draftWith(customerId, "currency", currency, l)).get("id").asString();
		send(token, id, Map.of());
		return id;
	}

	private void setDates(String id, String column, LocalDate date) {
		jdbc.update("update quote set " + column + " = ? where id = ?::uuid", date, id);
	}

	private String valueOf(JsonNode report, String currency) {
		for (JsonNode v : report.get("openValue")) {
			if (v.get("currency").asString().equals(currency)) {
				return v.get("value").asString();
			}
		}
		return null;
	}

	@Test
	void aRepSeesOnlyOwnFiguresAndAManagerSeesAll() throws Exception {
		String c1 = customer(rep1Token, "Own One", "DE");
		String c2 = customer(rep2Token, "Own Two", "FR");
		sent(rep1Token, c1, "USD", "GALVANIZED_WIRE", "10", "900");
		sent(rep2Token, c2, "USD", "GALVANIZED_WIRE", "20", "800");

		JsonNode mine = report(rep1Token);
		assertThat(mine.get("openCount").asInt()).isEqualTo(1);
		assertThat(mine.get("openTons").asString()).isEqualTo("10.000");
		assertThat(valueOf(mine, "USD")).isEqualTo("9000.00");

		JsonNode all = report(managerToken);
		assertThat(all.get("openCount").asInt()).isEqualTo(2);
		assertThat(all.get("openTons").asString()).isEqualTo("30.000");
		assertThat(valueOf(all, "USD")).isEqualTo("25000.00");

		JsonNode filtered = report(managerToken, "ownerId=" + rep2.getId());
		assertThat(filtered.get("openCount").asInt()).isEqualTo(1);
		assertThat(filtered.get("openTons").asString()).isEqualTo("20.000");
	}

	@Test
	void aRepPassingAnotherRepsOwnerIdGets403ButOwnIdIsFine() throws Exception {
		customer(rep1Token, "X", "DE");
		JsonNode err = api(403, "GET", URL + "?ownerId=" + rep2.getId(), null, rep1Token);
		assertThat(err.get("code").asString()).isEqualTo("FORBIDDEN");
		report(rep1Token, "ownerId=" + rep1.getId());
		api(401, "GET", URL, null, null);
	}

	@Test
	void valuesArePerCurrencyAndNeverMixed() throws Exception {
		String c = customer(rep1Token, "Multi", "DE");
		sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "10", "900");
		sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "1", "100");
		sent(rep1Token, c, "EUR", "GALVANIZED_WIRE", "5", "1000");

		JsonNode r = report(rep1Token);
		assertThat(r.get("openValue")).hasSize(2);
		assertThat(valueOf(r, "USD")).isEqualTo("9100.00");
		assertThat(valueOf(r, "EUR")).isEqualTo("5000.00");
		assertThat(valueOf(r, "TRY")).isNull();
		assertThat(r.get("openTons").asString()).isEqualTo("16.000");

		JsonNode eur = report(rep1Token, "currency=EUR");
		assertThat(eur.get("openCount").asInt()).isEqualTo(1);
		assertThat(eur.get("openValue")).hasSize(1);
	}

	@Test
	void draftsAreCountedSeparatelyAndSupersededIsExcluded() throws Exception {
		String c = customer(rep1Token, "Excl", "DE");
		sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "10", "900");
		createDraft(rep1Token, draft(c, line("TON", "99", "900", null)));
		String superseded = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "50", "900");
		jdbc.update("update quote set status = 'SUPERSEDED' where id = ?::uuid", superseded);
		String won = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "70", "900");
		jdbc.update("update quote set status = 'WON' where id = ?::uuid", won);

		JsonNode r = report(rep1Token);
		assertThat(r.get("openCount").asInt()).isEqualTo(1);
		assertThat(r.get("openTons").asString()).isEqualTo("10.000");
		assertThat(valueOf(r, "USD")).isEqualTo("9000.00");
		assertThat(r.get("draftCount").asInt()).isEqualTo(1);
		assertThat(r.get("countByStatus").get("SENT").asInt()).isEqualTo(1);
		assertThat(r.get("countByStatus").get("NEGOTIATING").asInt()).isEqualTo(0);
		assertThat(r.has("containerEstimate")).isFalse();
	}

	@Test
	void statusFilterSplitsSentAndNegotiating() throws Exception {
		String c = customer(rep1Token, "Neg", "DE");
		sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "10", "900");
		String neg = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "5", "900");
		jdbc.update("update quote set status = 'NEGOTIATING' where id = ?::uuid", neg);

		JsonNode all = report(rep1Token);
		assertThat(all.get("openCount").asInt()).isEqualTo(2);
		assertThat(all.get("countByStatus").get("SENT").asInt()).isEqualTo(1);
		assertThat(all.get("countByStatus").get("NEGOTIATING").asInt()).isEqualTo(1);

		JsonNode onlyNeg = report(rep1Token, "status=NEGOTIATING");
		assertThat(onlyNeg.get("openCount").asInt()).isEqualTo(1);
		assertThat(onlyNeg.get("openTons").asString()).isEqualTo("5.000");
		api(400, "GET", URL + "?status=WON", null, rep1Token);
	}

	@Test
	void unknownTonsMakeTheTotalALowerBound() throws Exception {
		String c = customer(rep1Token, "Unknown", "DE");
		sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "10", "900");
		// ROLL without a unit weight: tons unknown, never estimated.
		Map<String, Object> roll = line("ROLL", "100", "20", null);
		String id = createDraft(rep1Token, draft(c, line("TON", "4", "900", null), roll)).get("id").asString();
		send(rep1Token, id, Map.of());

		JsonNode r = report(rep1Token);
		assertThat(r.get("openCount").asInt()).isEqualTo(2);
		assertThat(r.get("openTons").asString()).isEqualTo("14.000");
		assertThat(r.get("tonsIncomplete").asBoolean()).isTrue();
		assertThat(r.get("incompleteQuoteCount").asInt()).isEqualTo(1);
		assertThat(r.get("tonsByCategory").get(0).get("tonsIncomplete").asBoolean()).isTrue();
		assertThat(r.get("tonsByCategory").get(0).get("unknownTonsLineCount").asInt()).isEqualTo(1);

		String complete = customer(rep2Token, "Complete", "DE");
		sent(rep2Token, complete, "USD", "GALVANIZED_WIRE", "3", "900");
		JsonNode ok = report(rep2Token);
		assertThat(ok.get("tonsIncomplete").asBoolean()).isFalse();
		assertThat(ok.get("incompleteQuoteCount").asInt()).isEqualTo(0);
	}

	@Test
	void expiringSoonOverdueAndFreightExpiredUseIstanbulToday() throws Exception {
		String c = customer(rep1Token, "Dates", "DE");
		String a = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "1", "900");
		String b = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "1", "900");
		String d = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "1", "900");
		String e = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "1", "900");
		// Expiring window is today..today+3 inclusive.
		setDates(a, "valid_until", TODAY);
		setDates(b, "valid_until", TODAY.plusDays(3));
		setDates(d, "valid_until", TODAY.plusDays(4));
		setDates(e, "valid_until", TODAY.minusDays(1));
		// Overdue: strictly before today.
		setDates(a, "next_follow_up_date", TODAY.minusDays(1));
		setDates(b, "next_follow_up_date", TODAY);
		setDates(d, "next_follow_up_date", null);
		// Freight: strictly before today.
		setDates(a, "freight_valid_until", TODAY.minusDays(1));
		setDates(b, "freight_valid_until", TODAY);

		JsonNode r = report(rep1Token);
		assertThat(r.get("asOf").asString()).isEqualTo("2026-11-09");
		assertThat(r.get("expiringSoonCount").asInt()).isEqualTo(2);
		assertThat(r.get("followUpOverdueCount").asInt()).isEqualTo(1);
		assertThat(r.get("freightExpiredCount").asInt()).isEqualTo(1);
	}

	@Test
	void ageBucketsHaveTheRightBoundaries() throws Exception {
		String c = customer(rep1Token, "Age", "DE");
		int[] ages = { 0, 3, 4, 7, 8, 14, 15, 30, 31 };
		for (int age : ages) {
			String id = sent(rep1Token, c, "USD", "GALVANIZED_WIRE", "1", "900");
			setDates(id, "sent_at", TODAY.minusDays(age));
		}
		JsonNode b = report(rep1Token).get("ageBuckets");
		assertThat(b.get("days0to3").asInt()).isEqualTo(2);
		assertThat(b.get("days4to7").asInt()).isEqualTo(2);
		assertThat(b.get("days8to14").asInt()).isEqualTo(2);
		assertThat(b.get("days15to30").asInt()).isEqualTo(2);
		assertThat(b.get("days30plus").asInt()).isEqualTo(1);
	}

	@Test
	void countryAndCategoryFiltersAndTonsByCategoryPerLine() throws Exception {
		String de = customer(rep1Token, "German", "DE");
		String fr = customer(rep1Token, "French", "FR");
		// One mixed quote: 10 t galvanized + 4 t mesh.
		Map<String, Object> mesh = line("TON", "4", "1200", null);
		mesh.put("productCategory", "WELDED_MESH_PANEL");
		String mixed = createDraft(rep1Token, draft(de, line("TON", "10", "900", null), mesh)).get("id").asString();
		send(rep1Token, mixed, Map.of());
		sent(rep1Token, fr, "USD", "BLACK_ANNEALED_WIRE", "7", "700");

		JsonNode all = report(rep1Token);
		assertThat(all.get("openCount").asInt()).isEqualTo(2);
		assertThat(categories(all)).containsExactly("GALVANIZED_WIRE=10.000", "BLACK_ANNEALED_WIRE=7.000",
				"WELDED_MESH_PANEL=4.000");

		JsonNode mesh1 = report(rep1Token, "productCategory=WELDED_MESH_PANEL");
		assertThat(mesh1.get("openCount").asInt()).isEqualTo(1);
		// Quote total tons (14) counts whole; tonsByCategory stays per line, for all categories of matching quotes.
		assertThat(mesh1.get("openTons").asString()).isEqualTo("14.000");
		assertThat(categories(mesh1)).containsExactly("GALVANIZED_WIRE=10.000", "WELDED_MESH_PANEL=4.000");

		JsonNode france = report(rep1Token, "countryCode=fr");
		assertThat(france.get("openCount").asInt()).isEqualTo(1);
		assertThat(categories(france)).containsExactly("BLACK_ANNEALED_WIRE=7.000");

		api(400, "GET", URL + "?countryCode=DEU", null, rep1Token);
	}

	private static List<String> categories(JsonNode report) {
		return report.get("tonsByCategory").valueStream()
				.map(n -> n.get("productCategory").asString() + "=" + n.get("tons").asString()).toList();
	}

	@Test
	void draftCountRespectsOwnerScopeAndFilters() throws Exception {
		String c1 = customer(rep1Token, "D1", "DE");
		String c2 = customer(rep2Token, "D2", "DE");
		createDraft(rep1Token, draft(c1, line("TON", "1", "900", null)));
		createDraft(rep2Token, draft(c2, line("TON", "1", "900", null)));
		createDraft(rep2Token, draft(c2, line("TON", "1", "900", null)));

		assertThat(report(rep1Token).get("draftCount").asInt()).isEqualTo(1);
		assertThat(report(managerToken).get("draftCount").asInt()).isEqualTo(3);
		assertThat(report(managerToken, "ownerId=" + rep2.getId()).get("draftCount").asInt()).isEqualTo(2);
		assertThat(report(managerToken).get("openCount").asInt()).isEqualTo(0);
	}
}
