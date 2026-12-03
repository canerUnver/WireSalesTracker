package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** F5: country rules, trade measures (EU token), matching and warnings on the quote, loss link and R41. */
class TradeMeasureIntegrationTest extends AbstractReportIntegrationTest {

	private Map<String, Object> measureBody(String name, List<String> scope, List<String> categories) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("name", name);
		m.put("type", "ANTI_DUMPING");
		m.put("scopeCountries", scope);
		m.put("productCategories", categories);
		m.put("status", "PROVISIONAL");
		m.put("dutyRate", "unconfirmed");
		return m;
	}

	private String adMeasure() throws Exception {
		return api(201, "POST", "/api/trade-measures",
				measureBody("EU AD753 welded mesh", List.of("EU"), List.of("WELDED_MESH_PANEL", "WELDED_FENCE_ROLL")),
				managerToken).get("id").asString();
	}

	private Map<String, Object> meshLine(String tons, String price, String melt) {
		Map<String, Object> l = line("TON", tons, price, null);
		l.put("productCategory", "WELDED_MESH_PANEL");
		if (melt != null) {
			l.put("meltCountry", melt);
		}
		return l;
	}

	private JsonNode sentMesh(String token, String customerId, String tons, String melt) throws Exception {
		String id = createDraft(token, draft(customerId, meshLine(tons, "900", melt))).get("id").asString();
		return send(token, id, Map.of());
	}

	// ---------------------------------------------------------------- country rules

	@Test
	void countryRulesAreReadableByEveryoneAndEditableByTheManager() throws Exception {
		assertThat(api(200, "GET", "/api/country-rules/de", null, rep1Token).get("requiredDocuments")).isEmpty();
		JsonNode saved = api(200, "PUT", "/api/country-rules/de",
				Map.of("requiredDocuments", List.of("EUR.1", "Mill certificate 3.1"), "notes", "REX not used"), managerToken);
		assertThat(saved.get("countryCode").asString()).isEqualTo("DE");
		assertThat(saved.get("requiredDocuments")).hasSize(2);
		assertThat(api(200, "GET", "/api/country-rules", null, rep1Token)).hasSize(1);
		api(403, "PUT", "/api/country-rules/de", Map.of("notes", "x"), rep1Token);
		api(400, "PUT", "/api/country-rules/germany", Map.of("notes", "x"), managerToken);
		api(409, "PUT", "/api/country-rules/de", Map.of("notes", "x", "version", saved.get("version").asInt() + 5), managerToken);
		JsonNode again = api(200, "PUT", "/api/country-rules/de",
				Map.of("notes", "second", "version", saved.get("version").asInt()), managerToken);
		assertThat(again.get("notes").asString()).isEqualTo("second");
		assertThat(again.get("requiredDocuments")).isEmpty();
	}

	// ------------------------------------------------------------- measures and matching

	@Test
	void tradeMeasuresAreManagerEditedAndNotSeeded() throws Exception {
		assertThat(api(200, "GET", "/api/trade-measures", null, rep1Token)).isEmpty();
		api(403, "POST", "/api/trade-measures", measureBody("x", List.of("DE"), List.of()), rep1Token);
		api(400, "POST", "/api/trade-measures", measureBody("x", List.of("GERMANY"), List.of()), managerToken);
		api(400, "POST", "/api/trade-measures", measureBody("x", List.of(), List.of()), managerToken);
		String id = adMeasure();
		assertThat(api(200, "GET", "/api/trade-measures/" + id, null, rep1Token).get("scopeCountries").get(0).asString())
				.isEqualTo("EU");
		Map<String, Object> off = measureBody("EU AD753 welded mesh", List.of("EU"), List.of());
		off.put("active", false);
		api(200, "PUT", "/api/trade-measures/" + id, off, managerToken);
		assertThat(api(200, "GET", "/api/trade-measures?active=true", null, rep1Token)).isEmpty();
		assertThat(api(200, "GET", "/api/trade-measures", null, rep1Token)).hasSize(1);
		api(403, "DELETE", "/api/trade-measures/" + id, null, rep1Token);
		api(204, "DELETE", "/api/trade-measures/" + id, null, managerToken);
		api(404, "GET", "/api/trade-measures/" + id, null, rep1Token);
	}

	@Test
	void quoteDetailShowsMatchingMeasuresCountryRuleAndWarningsThatNeverBlock() throws Exception {
		String measureId = adMeasure();
		api(200, "PUT", "/api/country-rules/DE", Map.of("requiredDocuments", List.of("EUR.1")), managerToken);
		String de = customer(rep1Token, "Mesh DE", "DE");
		String us = customer(rep1Token, "Mesh US", "US");

		// EU expands to DE: the mesh quote matches; sending without melt country still works and warns.
		JsonNode sent = sentMesh(rep1Token, de, "10", null);
		assertThat(sent.get("status").asString()).isEqualTo("SENT");
		assertThat(sent.get("tradeMeasures")).hasSize(1);
		assertThat(sent.get("tradeMeasures").get(0).get("id").asString()).isEqualTo(measureId);
		assertThat(sent.get("countryRule").get("requiredDocuments").get(0).asString()).isEqualTo("EUR.1");
		List<String> codes = sent.get("warnings").valueStream().map(w -> w.get("code").asString()).toList();
		assertThat(codes).containsExactlyInAnyOrder("TRADE_MEASURE", "MELT_COUNTRY_MISSING");

		// With a melt country the missing-melt warning goes; the line shows it (stored upper case).
		JsonNode withMelt = sentMesh(rep1Token, de, "10", "tr");
		assertThat(withMelt.get("lines").get(0).get("meltCountry").asString()).isEqualTo("TR");
		assertThat(withMelt.get("warnings").valueStream().map(w -> w.get("code").asString()).toList())
				.containsExactly("TRADE_MEASURE");

		// Wire is outside the category scope: no measure, but an EU customer without melt country is still advised.
		JsonNode wire = sentQuote(rep1Token, de, "10", "900");
		assertThat(wire.get("tradeMeasures")).isEmpty();
		assertThat(wire.get("warnings").valueStream().map(w -> w.get("code").asString()).toList())
				.containsExactly("MELT_COUNTRY_MISSING");

		// A non-EU destination matches nothing.
		JsonNode usMesh = sentMesh(rep1Token, us, "10", null);
		assertThat(usMesh.get("tradeMeasures")).isEmpty();
		assertThat(usMesh.get("warnings")).isEmpty();

		// A measure without categories covers every category.
		api(201, "POST", "/api/trade-measures", measureBody("Everything to DE", List.of("DE"), List.of()), managerToken);
		assertThat(api(200, "GET", "/api/quotes/" + wire.get("id").asString(), null, rep1Token).get("tradeMeasures"))
				.hasSize(1);
		api(400, "POST", "/api/quotes", draft(de, withLineMelt("DEU")), rep1Token);
	}

	private Map<String, Object> withLineMelt(String melt) {
		Map<String, Object> l = line("TON", "10", "900", null);
		l.put("meltCountry", melt);
		return l;
	}

	// -------------------------------------------------------------------- loss link

	@Test
	void aTradeMeasureLossCanLinkTheMeasureOnFollowUpAndCloseLost() throws Exception {
		String measureId = adMeasure();
		String de = customer(rep1Token, "Loss DE", "DE");
		String id = sentMesh(rep1Token, de, "10", null).get("id").asString();

		Map<String, Object> wrongReason = followUp("REJECTED", null);
		wrongReason.put("lostReason", "PRICE");
		wrongReason.put("tradeMeasureId", measureId);
		api(400, "POST", "/api/quotes/" + id + "/follow-ups", wrongReason, rep1Token);
		Map<String, Object> unknown = followUp("REJECTED", null);
		unknown.put("lostReason", "TRADE_MEASURE");
		unknown.put("tradeMeasureId", "00000000-0000-0000-0000-000000000001");
		api(400, "POST", "/api/quotes/" + id + "/follow-ups", unknown, rep1Token);
		Map<String, Object> stray = followUp("NO_RESPONSE", "2026-11-12");
		stray.put("tradeMeasureId", measureId);
		api(400, "POST", "/api/quotes/" + id + "/follow-ups", stray, rep1Token);

		Map<String, Object> ok = followUp("REJECTED", null);
		ok.put("lostReason", "TRADE_MEASURE");
		ok.put("tradeMeasureId", measureId);
		JsonNode lost = followUp(rep1Token, id, ok);
		assertThat(lost.get("status").asString()).isEqualTo("LOST");
		assertThat(lost.get("tradeMeasureId").asString()).isEqualTo(measureId);

		// Close as lost on an expired quote.
		String id2 = sentMesh(rep1Token, de, "5", null).get("id").asString();
		jdbc.update("update quote set valid_until = ? where id = ?::uuid", TODAY.minusDays(3), id2);
		currentUser.runAsSystem(expiry::expireOverdue);
		JsonNode closed = api(200, "POST", "/api/quotes/" + id2 + "/close-lost",
				Map.of("lostReason", "TRADE_MEASURE", "tradeMeasureId", measureId), rep1Token);
		assertThat(closed.get("tradeMeasureId").asString()).isEqualTo(measureId);

		// Deleting the measure clears the link; the quote stays lost.
		api(204, "DELETE", "/api/trade-measures/" + measureId, null, managerToken);
		JsonNode after = api(200, "GET", "/api/quotes/" + id, null, rep1Token);
		assertThat(after.get("tradeMeasureId").isNull()).isTrue();
		assertThat(after.get("status").asString()).isEqualTo("LOST");
	}

	// -------------------------------------------------------------------------- R41

	@Test
	void exposureReportCountsOpenWonConfirmedMissingMeltAndTaggedLosses() throws Exception {
		String measureId = adMeasure();
		String de = customer(rep1Token, "Exposure DE", "DE");
		String us = customer(rep1Token, "Exposure US", "US");

		sentMesh(rep1Token, de, "10", null); // open
		sentMesh(rep1Token, us, "99", null); // outside the country scope
		sentQuote(rep1Token, de, "77", "900"); // outside the category scope
		String awaiting = sentMesh(rep1Token, de, "5", null).get("id").asString();
		won(rep1Token, awaiting, TODAY, null);
		String confirmed = sentMesh(rep1Token, de, "8", "TR").get("id").asString();
		won(rep1Token, confirmed, TODAY, null);
		api(200, "PATCH", "/api/quotes/" + confirmed + "/order",
				Map.of("advanceReceivedAt", TODAY.toString(), "lcReceivedAt", TODAY.toString()), rep1Token);
		String old = sentMesh(rep1Token, de, "4", null).get("id").asString();
		won(rep1Token, old, TODAY.minusDays(120), null);
		String cancelled = sentMesh(rep1Token, de, "3", null).get("id").asString();
		won(rep1Token, cancelled, TODAY, null);
		api(200, "POST", "/api/quotes/" + cancelled + "/order/cancel", Map.of("reason", "NO_ADVANCE"), rep1Token);
		String lostId = sentMesh(rep1Token, de, "6", null).get("id").asString();
		Map<String, Object> reject = followUp("REJECTED", null);
		reject.put("lostReason", "TRADE_MEASURE");
		reject.put("tradeMeasureId", measureId);
		followUp(rep1Token, lostId, reject);
		jdbc.update("update quote set missed_at = ? where id = ?::uuid", LocalDate.of(2026, 10, 15), lostId);

		JsonNode r = api(200, "GET", "/api/reports/trade-measure-exposure", null, managerToken);
		assertThat(r.get("measures")).hasSize(1);
		JsonNode m = r.get("measures").get(0);
		assertThat(m.get("name").asString()).isEqualTo("EU AD753 welded mesh");
		assertThat(m.get("open").get("quotes").asInt()).isEqualTo(1);
		assertThat(m.get("open").get("tons").get("tons").asString()).isEqualTo("10.000");
		assertThat(money(m.get("open").get("value"), "USD")).isEqualTo("9000.00");
		assertThat(m.get("won").get("awaitingOrders").asInt()).isEqualTo(2); // 5 t and the 120-day-old 4 t
		assertThat(m.get("won").get("awaitingTons").get("tons").asString()).isEqualTo("9.000");
		assertThat(m.get("won").get("confirmedOrders").asInt()).isEqualTo(1);
		assertThat(m.get("won").get("confirmedTons").get("tons").asString()).isEqualTo("8.000");
		// Orders won in the last 90 days: awaiting, confirmed (cancelled left out); only the awaiting one lacks a melt country.
		assertThat(m.get("recentOrders").get("orders").asInt()).isEqualTo(2);
		assertThat(m.get("recentOrders").get("ordersMissingMeltCountry").asInt()).isEqualTo(1);
		assertThat(m.get("recentOrders").get("linesMissingMeltCountry").asInt()).isEqualTo(1);
		assertThat(m.get("lossesByMonth")).hasSize(1);
		assertThat(m.get("lossesByMonth").get(0).get("month").asString()).isEqualTo("2026-10-01");
		assertThat(m.get("lossesByMonth").get(0).get("count").asInt()).isEqualTo(1);
		assertThat(m.get("lossesByMonth").get(0).get("tons").get("tons").asString()).isEqualTo("6.000");

		api(403, "GET", "/api/reports/trade-measure-exposure", null, rep1Token);
	}
}
