package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

/**
 * F6: targets, R20 target attainment, R38 weekly digest and the CSV export (today = Monday 2026-11-09).
 *
 * <pre>
 * rep1: W1 10 t USD 9000 sent+won 11-03 | O1 5 t SENT since 10-28, valid until 11-12, follow-up overdue (11-05)
 *       a pending price approval on O1 | lost L1 (sent 11-04, missed 11-04)
 * rep2: W2 20 t USD 14000 sent+won 11-05 | three old wins (100, 70, 40 days ago) = a late reorder
 * </pre>
 */
class ManagementReportsIntegrationTest extends AbstractReportIntegrationTest {

	String o1;

	@BeforeEach
	void fixture() throws Exception {
		String de = customer(rep1Token, "Mgmt DE", "DE");
		String fr = customer(rep2Token, "Mgmt FR", "FR");
		String late = customer(rep2Token, "Late FR", "FR");
		String w1 = sent(rep1Token, de, "USD", "10", "900", LocalDate.of(2026, 11, 3));
		won(rep1Token, w1, LocalDate.of(2026, 11, 3), null);
		String w2 = sent(rep2Token, fr, "USD", "20", "700", LocalDate.of(2026, 11, 5));
		won(rep2Token, w2, LocalDate.of(2026, 11, 5), null);
		o1 = sent(rep1Token, de, "USD", "5", "900", LocalDate.of(2026, 10, 28));
		jdbc.update("update quote set valid_until = ?, next_follow_up_date = ? where id = ?::uuid", LocalDate.of(2026, 11, 12),
				LocalDate.of(2026, 11, 5), o1);
		String l1 = sent(rep1Token, de, "USD", "4", "900", LocalDate.of(2026, 11, 4));
		lost(rep1Token, l1, "PRICE", LocalDate.of(2026, 11, 4));
		for (int daysAgo : new int[] { 100, 70, 40 }) {
			LocalDate d = TODAY.minusDays(daysAgo);
			String id = sent(rep2Token, late, "USD", "10", "900", d);
			won(rep2Token, id, d, null);
		}
		jdbc.update("insert into price_approval (id, quote_id, requested_by, status, reason, created_at, updated_at) "
				+ "values (gen_random_uuid(), ?::uuid, ?::uuid, 'PENDING', 'competitor', now(), now())", o1, rep1.getId());
	}

	private void target(String repId, String month, Map<String, Object> body, String token, int status) throws Exception {
		api(status, "PUT", "/api/targets/" + repId + "/" + month, body, token);
	}

	@Test
	void targetsAreManagerOnlyUpsertAndScoped() throws Exception {
		target(rep1.getId().toString(), "2026-11", Map.of("tons", "20", "valueUsd", "18000"), managerToken, 200);
		target(rep1.getId().toString(), "2026-11", Map.of("tons", "25", "valueUsd", "18000"), managerToken, 200);
		target(rep2.getId().toString(), "2026-10", Map.of("tons", "30"), managerToken, 200);
		target(rep1.getId().toString(), "2026-11", Map.of("tons", "20"), rep1Token, 403);
		target(rep1.getId().toString(), "2026-13", Map.of("tons", "20"), managerToken, 400);
		target(rep1.getId().toString(), "2026-11", Map.of("tons", "-1"), managerToken, 400);
		target(manager.getId().toString(), "2026-11", Map.of("tons", "5"), managerToken, 400);
		JsonNode all = api(200, "GET", "/api/targets?year=2026", null, managerToken);
		assertThat(all).hasSize(2);
		assertThat(all.get(0).get("month").asString()).isEqualTo("2026-10-01");
		JsonNode mine = api(200, "GET", "/api/targets", null, rep1Token);
		assertThat(mine).hasSize(1);
		assertThat(mine.get(0).get("tons").asString()).isEqualTo("25.000");
		assertThat(mine.get(0).get("valueUsd").asString()).isEqualTo("18000.00");
		assertThat(mine.get(0).get("valueEur").isNull()).isTrue();
		api(403, "GET", "/api/targets?repId=" + rep2.getId(), null, rep1Token);
	}

	@Test
	void targetAttainmentWithYtdAndRunRate() throws Exception {
		target(rep1.getId().toString(), "2026-11", Map.of("tons", "20", "valueUsd", "18000"), managerToken, 200);
		target(rep1.getId().toString(), "2026-10", Map.of("tons", "40"), managerToken, 200);
		JsonNode r = report("target-attainment", "from=2026-11-01&to=2026-11-30", managerToken);
		JsonNode row = repRow(r.get("reps"), rep1.getId().toString());
		JsonNode p = row.get("period");
		assertThat(p.get("won").get("tons").get("tons").asString()).isEqualTo("10.000");
		assertThat(p.get("target").get("tons").asString()).isEqualTo("20.000");
		assertThat(p.get("tonsAttainment").asString()).isEqualTo("0.5000");
		assertThat(p.get("valueAttainment").get(0).get("currency").asString()).isEqualTo("USD");
		assertThat(p.get("valueAttainment").get(0).get("attainment").asString()).isEqualTo("0.5000");
		assertThat(p.get("confirmed").get("count").asInt()).isZero();
		assertThat(row.get("ytd").get("target").get("tons").asString()).isEqualTo("60.000");
		assertThat(row.get("ytd").get("tonsAttainment").asString()).isEqualTo("0.1667");
		// 6 business days elapsed (11-02..06, 11-09) of 21: 10 / 6 * 21
		assertThat(row.get("runRate").get("projectedTons").asString()).isEqualTo("35.000");
		assertThat(row.get("runRate").get("projectedAttainment").asString()).isEqualTo("1.7500");
		JsonNode noTarget = repRow(r.get("reps"), rep2.getId().toString());
		assertThat(noTarget.get("period").get("tonsAttainment").isNull()).isTrue();
		assertThat(noTarget.get("period").get("target").isNull()).isTrue();
		assertThat(noTarget.get("period").get("won").get("tons").get("tons").asString()).isEqualTo("20.000");
		// a quarter and a rep: own row only, another rep's id is 403
		JsonNode q = report("target-attainment", "granularity=QUARTER&from=2026-10-01&to=2026-12-31", rep1Token);
		assertThat(q.get("reps")).hasSize(1);
		assertThat(q.get("reps").get(0).get("period").get("target").get("tons").asString()).isEqualTo("60.000");
		api(403, "GET", "/api/reports/target-attainment?repId=" + rep2.getId(), null, rep1Token);
		api(400, "GET", "/api/reports/target-attainment?granularity=DAY", null, managerToken);
	}

	@Test
	void weeklyDigestForTheManager() throws Exception {
		JsonNode d = report("weekly-digest", "", managerToken);
		assertThat(d.get("audience").asString()).isEqualTo("MANAGER");
		assertThat(d.get("weekStart").asString()).isEqualTo("2026-11-02");
		assertThat(d.get("weekEnd").asString()).isEqualTo("2026-11-08");
		assertThat(d.get("week").get("sent").get("count").asInt()).isEqualTo(3); // W1, W2, L1
		assertThat(d.get("week").get("won").get("count").asInt()).isEqualTo(2);
		assertThat(d.get("week").get("won").get("tons").get("tons").asString()).isEqualTo("30.000");
		assertThat(d.get("week").get("missed").get("count").asInt()).isEqualTo(1);
		assertThat(d.get("previousWeek").get("sent").get("count").asInt()).isEqualTo(1); // O1
		assertThat(d.get("sameWeekLastYear").get("sent").get("count").asInt()).isZero();
		assertThat(d.get("openPipeline").get("count").asInt()).isEqualTo(1);
		assertThat(d.get("expiringThisWeek")).hasSize(1);
		assertThat(d.get("expiringThisWeek").get(0).get("validUntil").asString()).isEqualTo("2026-11-12");
		assertThat(d.get("overdueFollowUps")).hasSize(1);
		assertThat(d.get("overdueFollowUps").get(0).get("repId").asString()).isEqualTo(rep1.getId().toString());
		assertThat(d.get("overdueFollowUps").get(0).get("count").asInt()).isEqualTo(1);
		assertThat(d.get("topOpenDeals")).hasSize(1);
		assertThat(d.get("wonNotConfirmed")).hasSize(5);
		assertThat(d.get("lateReorders")).hasSize(1);
		assertThat(d.get("lateReorders").get(0).get("customer").asString()).isEqualTo("Late FR");
		assertThat(d.get("pendingPriceApprovals")).hasSize(1);
		assertThat(d.get("pendingPriceApprovals").get(0).get("quoteNo").asString()).isNotBlank();
		// an explicit weekStart is moved to its Monday
		assertThat(report("weekly-digest", "weekStart=2026-10-29", managerToken).get("weekStart").asString())
				.isEqualTo("2026-10-26");
	}

	@Test
	void weeklyDigestForARepIsOwnDataOnly() throws Exception {
		JsonNode d = report("weekly-digest", "", rep1Token);
		assertThat(d.get("audience").asString()).isEqualTo("REP");
		assertThat(d.get("week").isNull()).isTrue();
		assertThat(d.get("openPipeline").isNull()).isTrue();
		assertThat(d.get("pendingPriceApprovals").isNull()).isTrue();
		assertThat(d.get("expiringThisWeek")).hasSize(1);
		assertThat(d.get("overdueFollowUps")).hasSize(1);
		assertThat(d.get("wonNotConfirmed")).hasSize(1);
		assertThat(d.get("lateReorders")).isEmpty();
		JsonNode other = report("weekly-digest", "", rep2Token);
		assertThat(other.get("expiringThisWeek")).isEmpty();
		assertThat(other.get("overdueFollowUps")).isEmpty();
		assertThat(other.get("wonNotConfirmed")).hasSize(4);
		assertThat(other.get("lateReorders")).hasSize(1);
	}

	private String[] csv(String path, String token) throws Exception {
		MvcResult result = run(req("GET", path, null, token, "10.0.2.1"));
		assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
		assertThat(result.getResponse().getContentType()).startsWith("text/csv");
		byte[] body = result.getResponse().getContentAsByteArray();
		assertThat(body[0]).isEqualTo((byte) 0xEF);
		String text = new String(body, 3, body.length - 3, StandardCharsets.UTF_8);
		return text.split("\r\n");
	}

	@Test
	void csvExportOfTheListReportsWithTheSameScope() throws Exception {
		String[] won = csv("/api/reports/won?format=csv&from=2026-11-01&to=2026-11-30", rep1Token);
		assertThat(won[0]).startsWith("quoteId,quoteNo,customerId,customer,country,repId,rep,wonAt");
		assertThat(won).hasSize(2); // header + W1 only
		assertThat(won[1]).contains("Mgmt DE");
		assertThat(csv("/api/reports/won?format=csv&from=2026-11-01&to=2026-11-30", managerToken)).hasSize(3);
		assertThat(csv("/api/reports/won?format=csv&from=2026-11-01&to=2026-11-30&country=FR", managerToken)).hasSize(2);
		String[] missed = csv("/api/reports/missed?format=csv&from=2026-11-01&to=2026-11-30", managerToken);
		assertThat(missed).hasSize(2);
		assertThat(missed[0]).contains("missedAt").contains("reason");
		String[] awaiting = csv("/api/reports/order-confirmation?format=csv&from=2026-11-01&to=2026-11-30", rep1Token);
		assertThat(awaiting).hasSize(2);
		assertThat(awaiting[0]).contains("daysSinceWon").contains("overdue");
		String[] radar = csv("/api/reports/reorder-radar?format=csv", managerToken);
		assertThat(radar[0]).contains("expectedNextOrder").contains("status");
		assertThat(radar).hasSize(4); // the three customers with a win
		assertThat(radar[1]).contains("LATE");
		api(201, "POST", "/api/leads", Map.of("companyName", "Lead, \"Quoted\" Ltd"), rep1Token);
		String[] leads = csv("/api/leads?format=csv", rep1Token);
		assertThat(leads).hasSize(2);
		assertThat(leads[1]).contains("\"Lead, \"\"Quoted\"\" Ltd\"");
		assertThat(csv("/api/leads?format=csv", rep2Token)).hasSize(1);
		api(400, "GET", "/api/reports/won?format=xml", null, rep1Token);
		// JSON stays the default
		assertThat(report("won", "from=2026-11-01&to=2026-11-30", rep1Token).get("summary")).isNotNull();
	}

	@Test
	void weeklyDigestListsAreCappedAtTenWithTheFullCount() throws Exception {
		String de = customer(rep1Token, "Many Expiring", "DE");
		for (int i = 0; i < 12; i++) {
			String id = sent(rep1Token, de, "USD", "1", "900", LocalDate.of(2026, 11, 8));
			jdbc.update("update quote set valid_until = ? where id = ?::uuid", LocalDate.of(2026, 11, 11), id);
		}
		JsonNode manager = report("weekly-digest", "", managerToken);
		assertThat(manager.get("expiringThisWeek")).hasSize(10);
		assertThat(manager.get("expiringThisWeekCount").asInt()).isEqualTo(13); // O1 and the twelve new ones
		assertThat(manager.get("overdueFollowUps")).hasSize(1);
		assertThat(manager.get("overdueFollowUpsCount").asInt()).isEqualTo(1);
		assertThat(manager.get("wonNotConfirmed")).hasSize(5);
		assertThat(manager.get("wonNotConfirmedCount").asInt()).isEqualTo(5);
		assertThat(manager.get("lateReordersCount").asInt()).isEqualTo(1);
		assertThat(manager.get("pendingPriceApprovalsCount").asInt()).isEqualTo(1);
		assertThat(manager.get("topOpenDeals").size()).isLessThanOrEqualTo(5);

		JsonNode rep = report("weekly-digest", "", rep1Token);
		assertThat(rep.get("expiringThisWeek")).hasSize(10);
		assertThat(rep.get("expiringThisWeekCount").asInt()).isEqualTo(13);
		assertThat(rep.get("pendingPriceApprovalsCount").isNull()).isTrue();
		assertThat(report("weekly-digest", "", rep2Token).get("expiringThisWeekCount").asInt()).isZero();
	}
}
