package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * R23 Order confirmation and the confirmed / cancelled figures of R3, on one fixture (November 2026, today = 11-09).
 *
 * <pre>
 * rep1: C1 10 t USD 9000 won 11-02, confirmed 11-04 (2 days) | C2 10 t won 11-03, confirmed 11-09 (6 days)
 *       X1 10 t won 11-02, cancelled (NO_ADVANCE) | A1 10 t won 11-01, awaiting (8 days)
 * rep2: C3 20 t USD 14000 won 11-05, confirmed 11-06 (1 day) | A2 5 t won 11-09 awaiting
 * </pre>
 */
class OrderConfirmationReportIntegrationTest extends AbstractReportIntegrationTest {

	private static final String NOV = "from=2026-11-01&to=2026-11-30";

	String a1;
	String a2;

	/** A won quote: default terms need the advance and the L/C date; won_at is moved to {@code wonAt}. */
	private String wonOrder(String token, String customerId, String tons, String price, LocalDate wonAt) throws Exception {
		String id = sent(token, customerId, "USD", tons, price, wonAt);
		won(token, id, wonAt, null);
		return id;
	}

	private void confirm(String token, String id, LocalDate on) throws Exception {
		api(200, "PATCH", "/api/quotes/" + id + "/order",
				Map.of("advanceReceivedAt", on.toString(), "lcReceivedAt", on.toString()), token);
		jdbc.update("update quote set confirmed_at = ? where id = ?::uuid", on, id);
	}

	@BeforeEach
	void fixture() throws Exception {
		String de = customer(rep1Token, "Order DE", "DE");
		String fr = customer(rep2Token, "Order FR", "FR");
		String c1 = wonOrder(rep1Token, de, "10", "900", LocalDate.of(2026, 11, 2));
		confirm(rep1Token, c1, LocalDate.of(2026, 11, 4));
		String c2 = wonOrder(rep1Token, de, "10", "900", LocalDate.of(2026, 11, 3));
		confirm(rep1Token, c2, TODAY);
		String x1 = wonOrder(rep1Token, de, "10", "900", LocalDate.of(2026, 11, 2));
		api(200, "POST", "/api/quotes/" + x1 + "/order/cancel", Map.of("reason", "NO_ADVANCE"), rep1Token);
		a1 = wonOrder(rep1Token, de, "10", "900", LocalDate.of(2026, 11, 1));
		String c3 = wonOrder(rep2Token, fr, "20", "700", LocalDate.of(2026, 11, 5));
		confirm(rep2Token, c3, LocalDate.of(2026, 11, 6));
		a2 = wonOrder(rep2Token, fr, "5", "700", TODAY);
	}

	private JsonNode row(JsonNode report, String repId) {
		return repRow(report.get("reps"), repId);
	}

	@Test
	void reportsConfirmationShareMedianDaysCancellationsAndTheAwaitingList() throws Exception {
		JsonNode r = report("order-confirmation", NOV, managerToken);
		JsonNode overall = r.get("overall");
		assertThat(overall.get("won").get("count").asInt()).isEqualTo(6);
		assertThat(overall.get("confirmed").get("count").asInt()).isEqualTo(3);
		assertThat(overall.get("confirmed").get("tons").get("tons").asString()).isEqualTo("40.000");
		assertThat(overall.get("confirmedShare").asString()).isEqualTo("0.5000");
		assertThat(overall.get("medianDaysToConfirm").asString()).isEqualTo("2.0"); // 2, 6 and 1 days
		assertThat(overall.get("medianN").asInt()).isEqualTo(3);
		assertThat(overall.get("cancelled").get("count").asInt()).isEqualTo(1);
		assertThat(overall.get("cancelledByReason").get(0).get("reason").asString()).isEqualTo("NO_ADVANCE");
		assertThat(overall.get("cancelledByReason").get(0).get("tons").get("tons").asString()).isEqualTo("10.000");

		JsonNode rep1Row = row(r, rep1.getId().toString());
		assertThat(rep1Row.get("won").get("count").asInt()).isEqualTo(4);
		assertThat(rep1Row.get("confirmed").get("count").asInt()).isEqualTo(2);
		assertThat(rep1Row.get("confirmedShare").asString()).isEqualTo("0.5000");
		assertThat(rep1Row.get("medianDaysToConfirm").asString()).isEqualTo("4.0");
		assertThat(money(rep1Row.get("confirmed").get("value"), "USD")).isEqualTo("18000.00");
		JsonNode rep2Row = row(r, rep2.getId().toString());
		assertThat(rep2Row.get("medianDaysToConfirm").asString()).isEqualTo("1.0");
		assertThat(rep2Row.get("cancelled").get("count").asInt()).isZero();

		// Awaiting list: oldest first, with the age in days (today = 11-09).
		JsonNode awaiting = r.get("awaiting");
		assertThat(awaiting).hasSize(2);
		assertThat(awaiting.get(0).get("quoteId").asString()).isEqualTo(a1);
		assertThat(awaiting.get(0).get("daysSinceWon").asInt()).isEqualTo(8);
		assertThat(awaiting.get(0).get("overdue").asBoolean()).isFalse();
		assertThat(awaiting.get(1).get("quoteId").asString()).isEqualTo(a2);
		assertThat(awaiting.get(1).get("daysSinceWon").asInt()).isZero();
	}

	@Test
	void repsSeeOnlyTheirOwnOrdersAndWeeklyBucketsAreFilled() throws Exception {
		JsonNode mine = report("order-confirmation", NOV + "&granularity=WEEK", rep2Token);
		assertThat(mine.get("reps")).hasSize(1);
		assertThat(mine.get("overall").get("won").get("count").asInt()).isEqualTo(2);
		assertThat(mine.get("awaiting")).hasSize(1);
		assertThat(mine.get("awaiting").get(0).get("quoteId").asString()).isEqualTo(a2);
		api(403, "GET", "/api/reports/order-confirmation?repId=" + rep1.getId(), null, rep2Token);
		api(400, "GET", "/api/reports/order-confirmation?granularity=YEAR", null, managerToken);

		JsonNode week = null;
		for (JsonNode b : mine.get("overall").get("buckets")) {
			if (b.get("bucketStart").asString().equals("2026-11-02")) {
				week = b;
			}
		}
		assertThat(week.get("won").get("count").asInt()).isEqualTo(1); // C3 on 11-05; a2 is in the week of 11-09
	}

	@Test
	void wonReportGainsConfirmedAndCancelledButKeepsTheWonNumbers() throws Exception {
		JsonNode s = report("won", NOV, managerToken).get("summary");
		assertThat(s.get("won").get("count").asInt()).isEqualTo(6); // cancelled orders are still wins
		assertThat(s.get("confirmed").get("count").asInt()).isEqualTo(3);
		assertThat(money(s.get("confirmed").get("value"), "USD")).isEqualTo("32000.00");
		assertThat(s.get("cancelled").get("count").asInt()).isEqualTo(1);
		assertThat(s.get("cancelled").get("tons").get("tons").asString()).isEqualTo("10.000");
	}

	private java.util.List<String> awaitingIds(JsonNode report) {
		java.util.List<String> ids = new java.util.ArrayList<>();
		report.get("awaiting").forEach(a -> ids.add(a.get("quoteId").asString()));
		return ids;
	}

	@Test
	void theAwaitingListSaysWhatIsMissingAndIsSortedAndPaged() throws Exception {
		JsonNode r = report("order-confirmation", NOV, managerToken);
		JsonNode first = r.get("awaiting").get(0);
		assertThat(first.get("advanceRequired").asBoolean()).isTrue();
		assertThat(first.get("lcRequired").asBoolean()).isTrue();
		assertThat(first.get("missing").toString()).isEqualTo("[\"PROFORMA\",\"ADVANCE\",\"LC\"]");
		assertThat(r.get("awaitingTotalItems").asInt()).isEqualTo(2);
		assertThat(r.get("awaitingPage").asInt()).isZero();
		assertThat(r.get("awaitingSize").asInt()).isEqualTo(50);

		// Default: oldest win first (a1 won 11-01, a2 today).
		assertThat(awaitingIds(r)).containsExactly(a1, a2);
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=wonAt&dir=desc", managerToken))).containsExactly(a2, a1);
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=days&dir=desc", managerToken))).containsExactly(a1, a2);
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=customer", managerToken))).containsExactly(a1, a2); // Order DE, Order FR
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=customer&dir=desc", managerToken))).containsExactly(a2, a1);
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=tons", managerToken))).containsExactly(a2, a1); // 5 t, 10 t
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=rep&dir=desc", managerToken))).containsExactly(a2, a1);
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=value", managerToken))).containsExactly(a2, a1); // USD 3500 < 9000
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=missing", managerToken))).hasSize(2);
		assertThat(awaitingIds(report("order-confirmation", NOV + "&sort=piNo", managerToken))).hasSize(2);

		JsonNode page2 = report("order-confirmation", NOV + "&size=1&page=1", managerToken);
		assertThat(awaitingIds(page2)).containsExactly(a2);
		assertThat(page2.get("awaitingTotalItems").asInt()).isEqualTo(2);
		assertThat(page2.get("overall").get("won").get("count").asInt()).isEqualTo(6); // the tiles do not depend on paging
		assertThat(awaitingIds(report("order-confirmation", NOV + "&size=1&page=5", managerToken))).isEmpty();

		// ownerId narrows like repId.
		assertThat(awaitingIds(report("order-confirmation", NOV + "&ownerId=" + rep2.getId(), managerToken))).containsExactly(a2);
		api(403, "GET", "/api/reports/order-confirmation?" + NOV + "&ownerId=" + rep2.getId(), null, rep1Token);

		api(400, "GET", "/api/reports/order-confirmation?" + NOV + "&sort=wonTons", null, managerToken);
		api(400, "GET", "/api/reports/order-confirmation?" + NOV + "&dir=up", null, managerToken);
	}
}
