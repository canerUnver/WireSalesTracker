package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** docs/features/order-auto-close.md. Today is Monday 2026-11-09; the default is 60 days. */
class OrderAutoCloseIntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	QuoteOrderAutoCloseService autoClose;

	private String customerId;

	private String won(int wonDaysAgo) throws Exception {
		if (customerId == null) {
			customerId = customer(rep1Token, "Stale Co", "DE");
		}
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, id, followUp("ACCEPTED", null));
		jdbc.update("update quote set won_at = ? where id = ?::uuid", TODAY.minusDays(wonDaysAgo), id);
		return id;
	}

	private JsonNode get(String id, String token) throws Exception {
		return api(200, "GET", "/api/quotes/" + id, null, token);
	}

	private JsonNode awaitingItem(String id) throws Exception {
		for (JsonNode i : api(200, "GET", "/api/quotes/awaiting-confirmation", null, rep1Token).get("items")) {
			if (id.equals(i.get("id").asString())) {
				return i;
			}
		}
		return null;
	}

	@Test
	void aStaleOrderIsClosedOnceWithTheQuoteStayingWon() throws Exception {
		String id = won(61);
		String fresh = won(59);
		assertThat(autoClose.closeStale()).isEqualTo(1);
		JsonNode q = get(id, rep1Token);
		assertThat(q.get("status").asString()).isEqualTo("WON");
		assertThat(q.get("order").get("orderStatus").asString()).isEqualTo("CANCELLED");
		assertThat(q.get("order").get("cancelReason").asString()).isEqualTo("AUTO_CLOSED");
		assertThat(q.get("order").get("cancelledAt").asString()).isEqualTo("2026-11-09");
		assertThat(q.get("order").get("autoCloseOn").isNull()).isTrue();
		int systemRows = 0;
		for (JsonNode a : q.get("activities")) {
			if ("SYSTEM".equals(a.get("type").asString())) {
				systemRows++;
				assertThat(a.get("note").asString())
						.isEqualTo("Sipariş otomatik kapatıldı: 61 gün boyunca avans/akreditif kaydı girilmedi.");
			}
		}
		assertThat(systemRows).isEqualTo(1);
		assertThat(get(fresh, rep1Token).get("order").get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
		// Idempotent: a second run changes nothing and writes no second activity.
		assertThat(autoClose.closeStale()).isZero();
		assertThat(get(id, rep1Token).get("activities").size()).isEqualTo(q.get("activities").size());
	}

	@Test
	void ordersWithMoneyReceivedAreNeverClosed() throws Exception {
		String advance = won(400);
		String lc = won(400);
		jdbc.update("update quote set advance_received_at = ? where id = ?::uuid", TODAY.minusDays(300), advance);
		jdbc.update("update quote set lc_received_at = ? where id = ?::uuid", TODAY.minusDays(300), lc);
		assertThat(autoClose.closeStale()).isZero();
		assertThat(get(advance, rep1Token).get("order").get("autoCloseOn").isNull()).isTrue();
		assertThat(get(lc, rep1Token).get("order").get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
	}

	@Test
	void aProformaRestartsTheClock() throws Exception {
		String id = won(90);
		jdbc.update("update quote set pi_date = ? where id = ?::uuid", TODAY.minusDays(20), id);
		assertThat(autoClose.closeStale()).isZero();
		JsonNode order = get(id, rep1Token).get("order");
		assertThat(order.get("autoCloseOn").asString()).isEqualTo(TODAY.minusDays(20).plusDays(60).toString());
		assertThat(order.get("autoClosingSoon").asBoolean()).isFalse();
	}

	@Test
	void anOrderClosingWithinAWeekIsFlaggedOnTheListAndTheDetail() throws Exception {
		String id = won(55);
		JsonNode item = awaitingItem(id);
		assertThat(item.get("autoCloseOn").asString()).isEqualTo(TODAY.minusDays(55).plusDays(60).toString());
		assertThat(item.get("autoClosingSoon").asBoolean()).isTrue();
		assertThat(get(id, rep1Token).get("order").get("autoClosingSoon").asBoolean()).isTrue();
		assertThat(awaitingItem(won(40)).get("autoClosingSoon").asBoolean()).isFalse();
		JsonNode dueToday = awaitingItem(won(60));
		assertThat(dueToday.get("autoClosingSoon").asBoolean()).isTrue();
		assertThat(dueToday.get("autoCloseOn").asString()).isEqualTo("2026-11-09");
		assertThat(awaitingItem(won(53)).get("autoClosingSoon").asBoolean()).isTrue(); // 7 days left
		assertThat(awaitingItem(won(52)).get("autoClosingSoon").asBoolean()).isFalse(); // 8 days left
	}

	@Test
	void theJobWaitsForTheStartDateAndBacklogOrdersGetItAsDueDate() throws Exception {
		String id = won(200);
		api(200, "PUT", "/api/settings/order.autoCloseStartDate", Map.of("value", "2026-11-16"), managerToken);
		assertThat(autoClose.closeStale()).isZero();
		JsonNode item = awaitingItem(id);
		assertThat(item.get("autoCloseOn").asString()).isEqualTo("2026-11-16");
		assertThat(item.get("autoClosingSoon").asBoolean()).isTrue();
		api(200, "PUT", "/api/settings/order.autoCloseStartDate", Map.of("value", "2026-11-09"), managerToken);
		assertThat(autoClose.closeStale()).isEqualTo(1);
	}

	@Test
	void restoreReopensTheOrderWithAFullNewPeriod() throws Exception {
		String id = won(61);
		autoClose.closeStale();
		api(400, "POST", "/api/quotes/" + id + "/order/restore", Map.of("note", " "), rep1Token);
		api(404, "POST", "/api/quotes/" + id + "/order/restore", Map.of("note", "x"), rep2Token);
		JsonNode restored = api(200, "POST", "/api/quotes/" + id + "/order/restore", Map.of("note", "Customer called back"),
				rep1Token);
		JsonNode order = restored.get("order");
		assertThat(order.get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
		assertThat(order.get("cancelReason").isNull()).isTrue();
		assertThat(order.get("cancelledAt").isNull()).isTrue();
		assertThat(order.get("orderRestoredAt").asString()).isEqualTo("2026-11-09");
		assertThat(order.get("autoCloseOn").asString()).isEqualTo("2027-01-08");
		JsonNode last = restored.get("activities").get(restored.get("activities").size() - 1);
		assertThat(last.get("note").asString()).isEqualTo("Otomatik kapatılan sipariş yeniden açıldı: Customer called back");
		assertThat(autoClose.closeStale()).isZero();
		// No longer auto-closed: a second restore is a conflict, and so is a manual cancellation.
		assertThat(api(409, "POST", "/api/quotes/" + id + "/order/restore", Map.of("note", "again"), rep1Token).get("code")
				.asString()).isEqualTo("ORDER_NOT_AUTO_CLOSED");
		String manual = won(10);
		api(200, "POST", "/api/quotes/" + manual + "/order/cancel", Map.of("reason", "NO_ADVANCE"), rep1Token);
		assertThat(api(409, "POST", "/api/quotes/" + manual + "/order/restore", Map.of("note", "oops"), managerToken).get("code")
				.asString()).isEqualTo("ORDER_NOT_AUTO_CLOSED");
		// A manager may restore too.
		String other = won(70);
		autoClose.closeStale();
		assertThat(api(200, "POST", "/api/quotes/" + other + "/order/restore", Map.of("note", "ok"), managerToken).get("order")
				.get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
	}

	@Test
	void usersCannotCancelWithTheSystemReason() throws Exception {
		String id = won(5);
		JsonNode err = api(400, "POST", "/api/quotes/" + id + "/order/cancel", Map.of("reason", "AUTO_CLOSED"), rep1Token);
		assertThat(err.get("details").get("fields").get("reason").asString())
				.isEqualTo("Bu neden yalnızca sistem tarafından kullanılır.");
	}

	@Test
	void theSettingsAreValidated() throws Exception {
		for (String bad : new String[] { "20", "400", "21", "abc" }) {
			api(400, "PUT", "/api/settings/order.autoCloseDays", Map.of("value", bad), managerToken);
		}
		api(200, "PUT", "/api/settings/order.autoCloseDays", Map.of("value", "30"), managerToken);
		api(200, "PUT", "/api/settings/order.confirmationAlertDays", Map.of("value", "30"), managerToken);
		api(400, "PUT", "/api/settings/order.autoCloseDays", Map.of("value", "37"), managerToken); // <= alert days + 7
		api(200, "PUT", "/api/settings/order.autoCloseDays", Map.of("value", "38"), managerToken);
		api(400, "PUT", "/api/settings/order.autoCloseStartDate", Map.of("value", "soon"), managerToken);
		api(403, "PUT", "/api/settings/order.autoCloseDays", Map.of("value", "90"), rep1Token);
	}

	@Test
	void wonTonsStayAndTheOrderReportShowsTheClosedOrdersApart() throws Exception {
		won(61);
		won(10);
		String q = "from=2026-09-01&to=2026-11-30&granularity=MONTH";
		JsonNode before = api(200, "GET", "/api/reports/won?" + q, null, managerToken).get("summary");
		autoClose.closeStale();
		JsonNode after = api(200, "GET", "/api/reports/won?" + q, null, managerToken).get("summary");
		assertThat(after.get("won").toString()).isEqualTo(before.get("won").toString());
		assertThat(before.get("autoClosed").get("count").asInt()).isZero();
		assertThat(after.get("autoClosed").get("count").asInt()).isEqualTo(1);
		assertThat(after.get("cancelled").get("count").asInt()).isEqualTo(1);

		JsonNode r23 = api(200, "GET", "/api/reports/order-confirmation?" + q, null, managerToken);
		assertThat(r23.get("awaiting")).hasSize(1);
		assertThat(r23.get("overall").get("cancelledByReason").get(0).get("reason").asString()).isEqualTo("AUTO_CLOSED");
		assertThat(r23.get("awaiting").get(0).has("autoCloseOn")).isTrue();
	}
}
