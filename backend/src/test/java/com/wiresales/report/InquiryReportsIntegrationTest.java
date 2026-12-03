package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** R18 Inquiry response and R19 Lead source. "Today" is Monday 2026-11-09. */
class InquiryReportsIntegrationTest extends AbstractReportIntegrationTest {

	private static final String NOV = "from=2026-11-01&to=2026-11-30";

	/** A SENT quote whose inquiry arrived on {@code inquiry} and which was sent on {@code sentAt}. */
	private String answered(String token, String customerId, LocalDate inquiry, LocalDate sentAt) throws Exception {
		String id = sent(token, customerId, "USD", "10", "900", sentAt);
		jdbc.update("update quote set inquiry_received_at = ? where id = ?::uuid", inquiry, id);
		return id;
	}

	private String draftFrom(String token, String customerId, LocalDate inquiry, String tons) throws Exception {
		String id = createDraft(token, draft(customerId, line("TON", tons, "900", null))).get("id").asString();
		jdbc.update("update quote set inquiry_received_at = ? where id = ?::uuid", inquiry, id);
		return id;
	}

	private JsonNode repOf(JsonNode report, String repId) {
		return repRow(report.get("reps"), repId);
	}

	// ---------------------------------------------------------------- R18

	@Test
	void responseTimeIsMeasuredInBusinessDaysPerRepAndOverall() throws Exception {
		String de = customer(rep1Token, "Resp DE", "DE");
		String fr = customer(rep2Token, "Resp FR", "FR");
		LocalDate mon = LocalDate.of(2026, 11, 2);
		answered(rep1Token, de, mon, mon); // 0 business days
		answered(rep1Token, de, mon, mon.plusDays(1)); // 1
		answered(rep1Token, de, mon, mon.plusDays(3)); // 3
		answered(rep2Token, fr, LocalDate.of(2026, 11, 6), TODAY); // Friday to Monday = 1
		// A revision does not restart the clock: the first sentAt counts, the chain counts once.
		String first = answered(rep2Token, fr, mon, mon.plusDays(1)); // 1 business day, then revised today
		api(201, "POST", "/api/quotes/" + first + "/revise", draft(fr, line("TON", "10", "850", null)), rep2Token);
		// Open drafts (snapshot): Mon Nov 2 = 5 business days, Fri Nov 6 = 1, Thu Nov 5 = 2.
		draftFrom(rep1Token, de, mon, "5");
		draftFrom(rep1Token, de, LocalDate.of(2026, 11, 6), "5");
		draftFrom(rep2Token, fr, LocalDate.of(2026, 11, 5), "5");

		JsonNode r = report("inquiry-response", NOV, managerToken);
		JsonNode overall = r.get("overall").get("responseTime");
		assertThat(overall.get("n").asInt()).isEqualTo(5);
		assertThat(overall.get("medianBusinessDays").asString()).isEqualTo("1.0"); // 0,1,1,1,3
		assertThat(overall.get("shareWithin1").asString()).isEqualTo("0.8000");
		assertThat(overall.get("shareWithin2").asString()).isEqualTo("0.8000");

		JsonNode a = repOf(r, rep1.getId().toString()).get("responseTime");
		assertThat(a.get("n").asInt()).isEqualTo(3);
		assertThat(a.get("medianBusinessDays").asString()).isEqualTo("1.0");
		assertThat(a.get("shareWithin1").asString()).isEqualTo("0.6667");
		JsonNode b = repOf(r, rep2.getId().toString()).get("responseTime");
		assertThat(b.get("n").asInt()).isEqualTo(2);
		assertThat(b.get("shareWithin2").asString()).isEqualTo("1.0000");

		JsonNode od = r.get("overall").get("openDrafts");
		assertThat(od.get("days0to1").asInt()).isEqualTo(1);
		assertThat(od.get("days2to3").asInt()).isEqualTo(1);
		assertThat(od.get("days4plus").asInt()).isEqualTo(1);
		assertThat(repOf(r, rep1.getId().toString()).get("openDrafts").get("days4plus").asInt()).isEqualTo(1);

		JsonNode weekly = report("inquiry-response", NOV + "&granularity=WEEK", managerToken);
		JsonNode week = null;
		for (JsonNode bucket : weekly.get("buckets")) {
			if (bucket.get("bucketStart").asString().equals("2026-11-02")) {
				week = bucket;
			}
		}
		assertThat(week.get("responseTime").get("n").asInt()).isEqualTo(5);
		api(400, "GET", "/api/reports/inquiry-response?granularity=DAY", null, managerToken);
	}

	@Test
	void notQuotedIsReportedByReasonCategoryAndCountry() throws Exception {
		String de = customer(rep1Token, "NQ DE", "DE");
		String fr = customer(rep2Token, "NQ FR", "FR");
		String a = draftFrom(rep1Token, de, LocalDate.of(2026, 11, 3), "10");
		String b = draftFrom(rep2Token, fr, LocalDate.of(2026, 11, 4), "2");
		String outside = draftFrom(rep1Token, de, LocalDate.of(2026, 10, 20), "99");
		api(200, "POST", "/api/quotes/" + a + "/not-quoted", Map.of("reason", "SPEC_NOT_PRODUCED"), rep1Token);
		api(200, "POST", "/api/quotes/" + b + "/not-quoted", Map.of("reason", "QTY_TOO_SMALL"), rep2Token);
		api(200, "POST", "/api/quotes/" + outside + "/not-quoted", Map.of("reason", "CAPACITY"), rep1Token);

		JsonNode nq = report("inquiry-response", NOV, managerToken).get("overall").get("notQuoted");
		assertThat(nq.get("count").asInt()).isEqualTo(2);
		assertThat(nq.get("tons").get("tons").asString()).isEqualTo("12.000");
		assertThat(nq.get("byReason")).hasSize(2);
		assertThat(nq.get("byReason").get(0).get("key").asString()).isEqualTo("QTY_TOO_SMALL");
		assertThat(nq.get("byReason").get(1).get("tons").get("tons").asString()).isEqualTo("10.000");
		assertThat(nq.get("byCategory").get(0).get("key").asString()).isEqualTo("GALVANIZED_WIRE");
		assertThat(nq.get("byCategory").get(0).get("count").asInt()).isEqualTo(2);
		assertThat(nq.get("byCountry").get(0).get("key").asString()).isEqualTo("DE");
		assertThat(nq.get("byCountry").get(1).get("key").asString()).isEqualTo("FR");

		// NOT_QUOTED never leaks into the existing numbers.
		JsonNode perf = report("rep-performance", NOV, managerToken);
		for (JsonNode row : perf.get("reps")) {
			assertThat(row.get("overall").get("sent").get("count").asInt()).isZero();
		}
	}

	@Test
	void winRateByTimeToQuoteUsesTheR1RuleAndRepsSeeOnlyTheirOwnData() throws Exception {
		String de = customer(rep1Token, "WR DE", "DE");
		LocalDate mon = LocalDate.of(2026, 11, 2);
		// Five quick answers (0 business days): four won, one lost -> 0.8000. One slow answer (4+ days) won.
		for (int i = 0; i < 4; i++) {
			String id = answered(rep1Token, de, mon, mon);
			won(rep1Token, id, LocalDate.of(2026, 11, 5), null);
		}
		String lost = answered(rep1Token, de, mon, mon);
		lost(rep1Token, lost, "PRICE", LocalDate.of(2026, 11, 5));
		String slow = answered(rep1Token, de, mon, TODAY); // 5 business days
		won(rep1Token, slow, TODAY, null);

		JsonNode mine = report("inquiry-response", NOV, rep1Token);
		JsonNode buckets = mine.get("overall").get("winRateByTimeToQuote");
		assertThat(buckets.get(0).get("bucket").asString()).isEqualTo("0-1");
		assertThat(buckets.get(0).get("decided").asInt()).isEqualTo(5);
		assertThat(buckets.get(0).get("winRate").asString()).isEqualTo("0.8000");
		assertThat(buckets.get(2).get("bucket").asString()).isEqualTo("4+");
		assertThat(buckets.get(2).get("decided").asInt()).isEqualTo(1);
		assertThat(buckets.get(2).get("winRate").isNull()).isTrue(); // under 5 decided

		// A rep sees only their own row; another rep's id is 403.
		assertThat(mine.get("reps")).hasSize(1);
		api(403, "GET", "/api/reports/inquiry-response?repId=" + rep2.getId(), null, rep1Token);
		assertThat(report("inquiry-response", NOV, rep2Token).get("overall").get("responseTime").get("n").asInt()).isZero();
	}

	// ---------------------------------------------------------------- R19

	@Test
	void leadSourceCountsLeadsQuotesAndWinsPerSourceAndManagerOnly() throws Exception {
		Map<String, Object> l1 = Map.of("companyName", "Fair Lead One", "countryCode", "DE", "source", "FAIR", "sourceDetail", "Fair Verona");
		Map<String, Object> l2 = Map.of("companyName", "Fair Lead Two", "countryCode", "FR", "source", "FAIR", "sourceDetail", "Fair Verona");
		Map<String, Object> l3 = Map.of("companyName", "Web Lead", "countryCode", "IT", "source", "WEBSITE");
		String lead1 = api(201, "POST", "/api/leads", l1, rep1Token).get("id").asString();
		api(201, "POST", "/api/leads", l2, rep1Token);
		api(201, "POST", "/api/leads", l3, rep2Token);
		String customerId = api(200, "POST", "/api/leads/" + lead1 + "/convert", null, rep1Token).get("customer").get("id").asString();

		// A fair quote that is won, and a website quote that is only sent.
		Map<String, Object> fair = draft(customerId, line("TON", "10", "900", null));
		fair.put("source", "FAIR");
		fair.put("sourceDetail", "Fair Verona");
		String fairQuote = createDraft(rep1Token, fair).get("id").asString();
		send(rep1Token, fairQuote, Map.of());
		followUp(rep1Token, fairQuote, followUp("ACCEPTED", null));
		String frCustomer = customer(rep2Token, "Web Buyer", "FR");
		Map<String, Object> web = draft(frCustomer, line("TON", "5", "900", null));
		web.put("source", "WEBSITE");
		send(rep2Token, createDraft(rep2Token, web).get("id").asString(), Map.of());

		JsonNode r = report("lead-source", NOV, managerToken);
		JsonNode fairRow = null;
		JsonNode webRow = null;
		for (JsonNode row : r.get("sources")) {
			if ("FAIR".equals(row.get("source").asString())) {
				fairRow = row;
			}
			else if ("WEBSITE".equals(row.get("source").asString())) {
				webRow = row;
			}
		}
		assertThat(fairRow.get("sourceDetail").asString()).isEqualTo("Fair Verona");
		assertThat(fairRow.get("newLeads").asInt()).isEqualTo(2);
		assertThat(fairRow.get("convertedLeads").asInt()).isEqualTo(1);
		assertThat(fairRow.get("quotesSent").asInt()).isEqualTo(1);
		assertThat(fairRow.get("won").get("count").asInt()).isEqualTo(1);
		assertThat(fairRow.get("won").get("tons").get("tons").asString()).isEqualTo("10.000");
		assertThat(money(fairRow.get("won").get("value"), "USD")).isEqualTo("9000.00");
		assertThat(webRow.get("newLeads").asInt()).isEqualTo(1);
		assertThat(webRow.get("quotesSent").asInt()).isEqualTo(1);
		assertThat(webRow.get("won").get("count").asInt()).isZero();
		assertThat(webRow.get("winRate").isNull()).isTrue();

		JsonNode quarter = report("lead-source", "from=2026-10-01&to=2026-12-31&granularity=QUARTER", managerToken);
		assertThat(quarter.get("buckets")).hasSize(1);
		assertThat(quarter.get("buckets").get(0).get("bucketStart").asString()).isEqualTo("2026-10-01");
		assertThat(quarter.get("buckets").get(0).get("newLeads").asInt()).isEqualTo(3);

		api(403, "GET", "/api/reports/lead-source", null, rep1Token);
		// QUARTER is only for R19; R3 keeps its own list.
		api(400, "GET", "/api/reports/won?granularity=QUARTER", null, managerToken);
	}

	@Test
	void quotesWithoutASourceAreGroupedUnderANullSource() throws Exception {
		String customerId = customer(rep1Token, "No Source Co", "DE");
		sent(rep1Token, customerId, "USD", "10", "900", TODAY);
		JsonNode r = report("lead-source", NOV, managerToken);
		assertThat(r.get("sources")).hasSize(1);
		assertThat(r.get("sources").get(0).get("source").isNull()).isTrue();
		assertThat(r.get("sources").get(0).get("quotesSent").asInt()).isEqualTo(1);
	}
}
