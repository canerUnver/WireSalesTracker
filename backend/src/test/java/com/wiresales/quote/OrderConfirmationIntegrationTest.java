package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Order confirmation after a win: PI and received dates, the confirmation rule, cancel and the awaiting list. */
class OrderConfirmationIntegrationTest extends AbstractQuoteIntegrationTest {

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	/** A WON quote with the default terms (30% advance, L/C at sight): both received dates are required. */
	private String wonQuote(String token, String customerId) throws Exception {
		// The inquiry came in on 11-01 so that the PI and payment dates of the tests are not before it.
		String id = createDraft(token, draftWith(customerId, "inquiryReceivedAt", "2026-11-01", line("TON", "10", "900", null)))
				.get("id").asString();
		send(token, id, Map.of());
		followUp(token, id, followUp("ACCEPTED", null));
		return id;
	}

	private JsonNode order(String token, String id, Map<String, Object> body) throws Exception {
		return api(200, "PATCH", "/api/quotes/" + id + "/order", body, token);
	}

	@Test
	void aWinStartsAwaitingConfirmation() throws Exception {
		String id = wonQuote(rep1Token, customer(rep1Token, "Won Order Co", "DE"));
		JsonNode o = api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("order");
		assertThat(o.get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
		assertThat(o.get("advanceRequired").asBoolean()).isTrue();
		assertThat(o.get("lcRequired").asBoolean()).isTrue();
		// A quote that is not WON has no order.
		String sent = sentQuote(rep1Token, customer(rep1Token, "Sent Co", "DE"), "5", "900").get("id").asString();
		assertThat(api(200, "GET", "/api/quotes/" + sent, null, rep1Token).get("order").isNull()).isTrue();
		assertThat(code(api(409, "PATCH", "/api/quotes/" + sent + "/order", Map.of("piNo", "PI-1"), rep1Token)))
				.isEqualTo("INVALID_STATUS_TRANSITION");
		api(409, "POST", "/api/quotes/" + sent + "/order/cancel", Map.of("reason", "NO_ADVANCE"), rep1Token);
	}

	@Test
	void advanceAndLcPaymentsConfirmOnTheLatestDate() throws Exception {
		String id = wonQuote(rep1Token, customer(rep1Token, "Both Dates Co", "DE"));
		JsonNode a = order(rep1Token, id, Map.of("piNo", "PI-2026-001", "piDate", "2026-11-05"));
		assertThat(a.get("order").get("piNo").asString()).isEqualTo("PI-2026-001");
		assertThat(a.get("order").get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
		JsonNode b = order(rep1Token, id, Map.of("lcReceivedAt", "2026-11-08"));
		assertThat(b.get("order").get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION"); // advance missing
		JsonNode c = order(rep1Token, id, Map.of("advanceReceivedAt", "2026-11-06"));
		assertThat(c.get("order").get("orderStatus").asString()).isEqualTo("CONFIRMED");
		assertThat(c.get("order").get("confirmedAt").asString()).isEqualTo("2026-11-08"); // the latest of the two
		assertThat(c.get("order").get("piNo").asString()).isEqualTo("PI-2026-001"); // earlier values are kept
		assertThat(c.get("status").asString()).isEqualTo("WON");
		JsonNode last = c.get("activities").get(c.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("SYSTEM");

		// A blank PI number clears it; the confirmation stays.
		assertThat(order(rep1Token, id, Map.of("piNo", " ")).get("order").get("piNo").isNull()).isTrue();
	}

	@Test
	void fullAdvanceNeedsOnlyTheAdvanceAndNoPaymentTermsNeedOnlyThePi() throws Exception {
		String customerId = customer(rep1Token, "Terms Co", "DE");
		java.util.Map<String, Object> prepaid = draft(customerId, line("TON", "10", "900", null));
		prepaid.put("advancePercent", 100);
		prepaid.put("inquiryReceivedAt", "2026-11-01");
		prepaid.remove("balanceMethod");
		String a = createDraft(rep1Token, prepaid).get("id").asString();
		send(rep1Token, a, Map.of());
		followUp(rep1Token, a, followUp("ACCEPTED", null));
		JsonNode confirmed = order(rep1Token, a, Map.of("advanceReceivedAt", "2026-11-04"));
		assertThat(confirmed.get("order").get("orderStatus").asString()).isEqualTo("CONFIRMED");
		assertThat(confirmed.get("order").get("confirmedAt").asString()).isEqualTo("2026-11-04");
		assertThat(confirmed.get("order").get("lcRequired").asBoolean()).isFalse();

		java.util.Map<String, Object> openAccount = draft(customerId, line("TON", "10", "900", null));
		openAccount.put("advancePercent", 0);
		openAccount.put("inquiryReceivedAt", "2026-11-01");
		openAccount.put("balanceMethod", "OPEN_ACCOUNT_INSURED");
		String b = createDraft(rep1Token, openAccount).get("id").asString();
		send(rep1Token, b, Map.of());
		followUp(rep1Token, b, followUp("ACCEPTED", null));
		JsonNode afterNumber = order(rep1Token, b, Map.of("piNo", "PI-7"));
		assertThat(afterNumber.get("order").get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION"); // PI date missing
		JsonNode afterDate = order(rep1Token, b, Map.of("piDate", "2026-11-07"));
		assertThat(afterDate.get("order").get("orderStatus").asString()).isEqualTo("CONFIRMED");
		assertThat(afterDate.get("order").get("confirmedAt").asString()).isEqualTo("2026-11-07");
		assertThat(afterDate.get("order").get("advanceRequired").asBoolean()).isFalse();
	}

	@Test
	void futureDatesAreRejectedAndOtherRepsGetA404() throws Exception {
		String id = wonQuote(rep1Token, customer(rep1Token, "Guard Order Co", "DE"));
		JsonNode error = api(400, "PATCH", "/api/quotes/" + id + "/order", Map.of("advanceReceivedAt", "2026-11-10"), rep1Token);
		assertThat(error.get("details").get("fields").has("advanceReceivedAt")).isTrue();
		api(404, "PATCH", "/api/quotes/" + id + "/order", Map.of("piNo", "x"), rep2Token);
		api(404, "POST", "/api/quotes/" + id + "/order/cancel", Map.of("reason", "NO_ADVANCE"), rep2Token);
		// The manager may act on a rep's order.
		assertThat(order(managerToken, id, Map.of("piNo", "PI-M")).get("order").get("piNo").asString()).isEqualTo("PI-M");
	}

	@Test
	void cancelKeepsTheQuoteWonAndFreezesTheOrder() throws Exception {
		String id = wonQuote(rep1Token, customer(rep1Token, "Cancel Co", "DE"));
		api(400, "POST", "/api/quotes/" + id + "/order/cancel", Map.of(), rep1Token);
		api(400, "POST", "/api/quotes/" + id + "/order/cancel", Map.of("reason", "OTHER"), rep1Token);
		JsonNode cancelled = api(200, "POST", "/api/quotes/" + id + "/order/cancel",
				Map.of("reason", "NO_ADVANCE", "note", "Never paid"), rep1Token);
		assertThat(cancelled.get("status").asString()).isEqualTo("WON");
		assertThat(cancelled.get("order").get("orderStatus").asString()).isEqualTo("CANCELLED");
		assertThat(cancelled.get("order").get("cancelReason").asString()).isEqualTo("NO_ADVANCE");
		assertThat(cancelled.get("order").get("cancelledAt").asString()).isEqualTo("2026-11-09");
		assertThat(code(api(409, "POST", "/api/quotes/" + id + "/order/cancel", Map.of("reason", "NO_LC"), rep1Token)))
				.isEqualTo("ORDER_CANCELLED");
		assertThat(code(api(409, "PATCH", "/api/quotes/" + id + "/order", Map.of("piNo", "x"), rep1Token)))
				.isEqualTo("ORDER_CANCELLED");
		// Cancelled orders leave the awaiting list.
		assertThat(api(200, "GET", "/api/quotes/awaiting-confirmation", null, rep1Token).get("items")).isEmpty();
	}

	@Test
	void awaitingListShowsOwnOrdersWithAgeAndTheAlertThreshold() throws Exception {
		String customerId = customer(rep1Token, "Awaiting Co", "DE");
		String old = wonQuote(rep1Token, customerId);
		String fresh = wonQuote(rep1Token, customerId);
		String confirmed = wonQuote(rep1Token, customerId);
		order(rep1Token, confirmed, Map.of("advanceReceivedAt", "2026-11-05", "lcReceivedAt", "2026-11-06"));
		String other = wonQuote(rep2Token, customer(rep2Token, "Other Awaiting", "FR"));
		jdbc.update("update quote set won_at = ? where id = ?::uuid", TODAY.minusDays(15), old);
		jdbc.update("update quote set won_at = ? where id = ?::uuid", TODAY.minusDays(14), fresh);

		JsonNode mine = api(200, "GET", "/api/quotes/awaiting-confirmation", null, rep1Token);
		assertThat(mine.get("alertDays").asInt()).isEqualTo(14);
		assertThat(mine.get("items")).hasSize(2);
		assertThat(mine.get("items").get(0).get("id").asString()).isEqualTo(old); // oldest first
		assertThat(mine.get("items").get(0).get("daysSinceWon").asInt()).isEqualTo(15);
		assertThat(mine.get("items").get(0).get("overdue").asBoolean()).isTrue();
		assertThat(mine.get("items").get(1).get("daysSinceWon").asInt()).isEqualTo(14);
		assertThat(mine.get("items").get(1).get("overdue").asBoolean()).isFalse(); // over 14 days is overdue, 14 is not
		assertThat(mine.get("items").get(0).get("wonTotal").asString()).isEqualTo("9000.00");

		assertThat(api(200, "GET", "/api/quotes/awaiting-confirmation", null, managerToken).get("items")).hasSize(3);
		assertThat(api(200, "GET", "/api/quotes/awaiting-confirmation?ownerId=" + rep2.getId(), null, managerToken)
				.get("items").get(0).get("id").asString()).isEqualTo(other);
		api(403, "GET", "/api/quotes/awaiting-confirmation?ownerId=" + rep2.getId(), null, rep1Token);

		api(200, "PUT", "/api/settings/order.confirmationAlertDays", Map.of("value", "20"), managerToken);
		assertThat(api(200, "GET", "/api/quotes/awaiting-confirmation", null, rep1Token).get("items").get(0).get("overdue")
				.asBoolean()).isFalse();
	}

	@Test
	void reopeningAWonQuoteClearsTheOrder() throws Exception {
		String id = wonQuote(rep1Token, customer(rep1Token, "Reopen Order Co", "DE"));
		order(rep1Token, id, Map.of("piNo", "PI-9", "advanceReceivedAt", "2026-11-05"));
		JsonNode reopened = api(200, "POST", "/api/quotes/" + id + "/reopen", Map.of("note", "Renegotiate"), managerToken);
		assertThat(reopened.get("order").isNull()).isTrue();
		// Winning it again starts a fresh order.
		JsonNode again = followUp(rep1Token, id, followUp("ACCEPTED", null));
		assertThat(again.get("order").get("orderStatus").asString()).isEqualTo("AWAITING_CONFIRMATION");
		assertThat(again.get("order").get("piNo").isNull()).isTrue();
	}
}
