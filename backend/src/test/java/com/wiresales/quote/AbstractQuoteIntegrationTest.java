package com.wiresales.quote;

import com.wiresales.AbstractIntegrationTest;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import tools.jackson.databind.JsonNode;

/**
 * Shared setup for quote integration tests: a manager and two reps with tokens, and small request builders. "Today" is
 * Monday 2026-11-09 (Istanbul) unless a test moves the clock; call {@link #login()} after moving it, because access
 * tokens are validated against the same clock.
 */
public abstract class AbstractQuoteIntegrationTest extends AbstractIntegrationTest {

	protected static final LocalDate TODAY = LocalDate.of(2026, 11, 9);

	protected AppUser manager;
	protected AppUser rep1;
	protected AppUser rep2;
	protected String managerToken;
	protected String rep1Token;
	protected String rep2Token;

	@BeforeEach
	void quoteUsers() throws Exception {
		manager = createUser("boss@example.com", "The Boss", Role.MANAGER);
		rep1 = createUser("rep1@example.com", "Can Rep", Role.REP);
		rep2 = createUser("rep2@example.com", "Deniz Rep", Role.REP);
		login();
	}

	protected void login() throws Exception {
		managerToken = accessToken("boss@example.com", PASSWORD);
		rep1Token = accessToken("rep1@example.com", PASSWORD);
		rep2Token = accessToken("rep2@example.com", PASSWORD);
	}

	/** Moves the clock by whole days and refreshes the tokens. */
	protected void advanceDays(int days) throws Exception {
		clock.advance(Duration.ofDays(days));
		login();
	}

	protected JsonNode api(int status, String method, String path, Object body, String token) throws Exception {
		return expect(status, req(method, path, body, token, "10.0.2.1"));
	}

	protected String customer(String token, String name, String country) throws Exception {
		return api(201, "POST", "/api/customers", Map.of("name", name, "countryCode", country), token).get("id").asString();
	}

	protected static Map<String, Object> line(String unit, String quantity, String unitPrice, String unitWeightKg) {
		Map<String, Object> line = new LinkedHashMap<>();
		line.put("productCategory", "GALVANIZED_WIRE");
		line.put("specification", "BWG 18, 60 gsm");
		line.put("unit", unit);
		line.put("quantity", quantity);
		line.put("unitPrice", unitPrice);
		if (unitWeightKg != null) {
			line.put("unitWeightKg", unitWeightKg);
		}
		return line;
	}

	/** A complete DRAFT body: USD, FOB Izmir, 30% advance + LC at sight, 4 to 6 weeks. Tests change what they need. */
	@SafeVarargs
	protected static Map<String, Object> draft(String customerId, Map<String, Object>... lines) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("customerId", customerId);
		body.put("currency", "USD");
		body.put("incoterm", "FOB");
		body.put("namedPlace", "Izmir");
		body.put("advancePercent", 30);
		body.put("balanceMethod", "LC_AT_SIGHT");
		body.put("leadTimeWeeksMin", 4);
		body.put("leadTimeWeeksMax", 6);
		body.put("lines", new ArrayList<>(List.of(lines)));
		return body;
	}

	protected Map<String, Object> draftWith(String customerId, String key, Object value, Map<String, Object>... lines) {
		Map<String, Object> body = draft(customerId, lines);
		body.put(key, value);
		return body;
	}

	protected JsonNode createDraft(String token, Map<String, Object> body) throws Exception {
		return api(201, "POST", "/api/quotes", body, token);
	}

	protected JsonNode send(String token, String quoteId, Map<String, Object> body) throws Exception {
		return api(200, "POST", "/api/quotes/" + quoteId + "/send", body, token);
	}

	/** Creates a one-line TON quote and marks it SENT with default dates. */
	protected JsonNode sentQuote(String token, String customerId, String tons, String price) throws Exception {
		String id = createDraft(token, draft(customerId, line("TON", tons, price, null))).get("id").asString();
		return send(token, id, Map.of());
	}

	protected static Map<String, Object> followUp(String outcome, String nextDate) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("channel", "PHONE");
		body.put("outcome", outcome);
		if (nextDate != null) {
			body.put("nextFollowUpDate", nextDate);
		}
		return body;
	}

	protected JsonNode followUp(String token, String quoteId, Map<String, Object> body) throws Exception {
		return api(200, "POST", "/api/quotes/" + quoteId + "/follow-ups", body, token);
	}

	protected static List<String> ids(JsonNode array) {
		return array.valueStream().map(n -> n.get("id").asString()).toList();
	}
}
