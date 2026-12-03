package com.wiresales.report;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.quote.AbstractQuoteIntegrationTest;
import com.wiresales.quote.QuoteExpiryService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * Fixture builders for the sales reports. Statuses are reached through the real API; the report dates (sent_at, won_at,
 * missed_at) are then set directly so each fixture quote lands where the test needs it. "Today" is 2026-11-09.
 */
abstract class AbstractReportIntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	QuoteExpiryService expiry;
	@Autowired
	CurrentUserProvider currentUser;

	/** A SENT one-line TON GALVANIZED_WIRE quote with the given currency; sent_at is moved to {@code sentAt}. */
	protected String sent(String token, String customerId, String currency, String tons, String price, LocalDate sentAt)
			throws Exception {
		Map<String, Object> l = line("TON", tons, price, null);
		String id = createDraft(token, draftWith(customerId, "currency", currency, l)).get("id").asString();
		send(token, id, Map.of());
		jdbc.update("update quote set sent_at = ? where id = ?::uuid", sentAt, id);
		return id;
	}

	/** Accepts the quote (all lines in full unless {@code wonQty} is given for line 1) and sets won_at. */
	protected void won(String token, String id, LocalDate wonAt, String wonQty) throws Exception {
		Map<String, Object> body = followUp("ACCEPTED", null);
		if (wonQty != null) {
			JsonNode detail = api(200, "GET", "/api/quotes/" + id, null, token);
			body.put("wonQuantities", List.of(Map.of("quoteLineId", detail.get("lines").get(0).get("id").asString(),
					"wonQuantity", wonQty)));
		}
		followUp(token, id, body);
		jdbc.update("update quote set won_at = ? where id = ?::uuid", wonAt, id);
	}

	protected void lost(String token, String id, String reason, LocalDate missedAt) throws Exception {
		Map<String, Object> body = followUp("REJECTED", null);
		body.put("lostReason", reason);
		followUp(token, id, body);
		jdbc.update("update quote set missed_at = ? where id = ?::uuid", missedAt, id);
	}

	/** Lets the daily job expire the quote (valid_until set 3 days back), then moves missed_at. */
	protected void expire(String id, LocalDate missedAt) {
		jdbc.update("update quote set valid_until = ? where id = ?::uuid", TODAY.minusDays(3), id);
		currentUser.runAsSystem(expiry::expireOverdue);
		jdbc.update("update quote set missed_at = ? where id = ?::uuid", missedAt, id);
	}

	protected JsonNode report(String path, String query, String token) throws Exception {
		return api(200, "GET", "/api/reports/" + path + (query.isEmpty() ? "" : "?" + query), null, token);
	}

	/** The value of one currency in a list of {currency, value}, or null. */
	protected static String money(JsonNode list, String currency) {
		for (JsonNode v : list) {
			if (v.get("currency").asString().equals(currency)) {
				return v.get("value").asString();
			}
		}
		return null;
	}

	protected JsonNode repRow(JsonNode rows, String repId) {
		for (JsonNode r : rows) {
			if (r.get("repId").asString().equals(repId)) {
				return r;
			}
		}
		return null;
	}
}
