package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.auth.CurrentUserProvider;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Quote creation, units and tons, limits, Mark as sent and its date rules. */
class QuoteLifecycleIntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	CurrentUserProvider currentUser;

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	private static JsonNode fields(JsonNode error) {
		return error.get("details").get("fields");
	}

	@Test
	void repSearchesQuickCreatesAddsALineAndMarksTheQuoteSent() throws Exception {
		assertThat(api(200, "GET", "/api/customers?q=acme", null, rep1Token)).isEmpty();
		String customerId = customer(rep1Token, "Acme GmbH", "DE");

		JsonNode draft = createDraft(rep1Token, draft(customerId, line("TON", "24.5", "812.35", null)));
		assertThat(draft.get("status").asString()).isEqualTo("DRAFT");
		assertThat(draft.get("quoteNo").asString()).isEqualTo("Q-2026-00001");
		assertThat(draft.get("revisionNo").asInt()).isEqualTo(1);
		assertThat(draft.get("owner").get("id").asString()).isEqualTo(rep1.getId().toString());
		assertThat(draft.get("sentAt").isNull()).isTrue();

		JsonNode sent = send(rep1Token, draft.get("id").asString(), Map.of());
		assertThat(sent.get("status").asString()).isEqualTo("SENT");
		assertThat(sent.get("sentAt").asString()).isEqualTo("2026-11-09");
		// Default settings: validUntil = sentAt + 7, follow-up = sentAt + 3 business days (Monday -> Thursday).
		assertThat(sent.get("validityDays").asInt()).isEqualTo(7);
		assertThat(sent.get("validUntil").asString()).isEqualTo("2026-11-16");
		assertThat(sent.get("nextFollowUpDate").asString()).isEqualTo("2026-11-12");
		assertThat(sent.get("quoteTotal").asString()).isEqualTo("19902.58");
		assertThat(sent.get("activities")).hasSize(1);
		assertThat(sent.get("activities").get(0).get("type").asString()).isEqualTo("STATUS_CHANGE");
		assertThat(sent.get("activities").get(0).get("fromStatus").asString()).isEqualTo("DRAFT");
		assertThat(sent.get("activities").get(0).get("toStatus").asString()).isEqualTo("SENT");
		assertThat(sent.get("activities").get(0).get("userName").asString()).isEqualTo("Can Rep");
	}

	@Test
	void quoteSentOnFridayIsFollowedUpOnWednesday() throws Exception {
		String customerId = customer(rep1Token, "Friday Co", "DE");
		clock.set(java.time.Instant.parse("2026-11-06T09:00:00Z")); // Friday
		login();
		JsonNode sent = sentQuote(rep1Token, customerId, "10", "900");
		assertThat(sent.get("sentAt").asString()).isEqualTo("2026-11-06");
		assertThat(sent.get("nextFollowUpDate").asString()).isEqualTo("2026-11-11");
	}

	@Test
	void validityCanBeEnteredAsDaysOrAsDate() throws Exception {
		String customerId = customer(rep1Token, "Validity Co", "DE");

		String a = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		JsonNode byDate = send(rep1Token, a, Map.of("validUntil", "2026-11-19"));
		assertThat(byDate.get("validityDays").asInt()).isEqualTo(10);

		String b = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + b + "/send", Map.of("validUntil", "2026-12-10"), rep1Token))
				.has("validUntil")).isTrue();
		assertThat(code(api(400, "POST", "/api/quotes/" + b + "/send", Map.of("validityDays", 31), rep1Token)))
				.isEqualTo("VALIDATION_ERROR");
		assertThat(code(api(400, "POST", "/api/quotes/" + b + "/send",
				Map.of("validityDays", 5, "validUntil", "2026-11-15"), rep1Token))).isEqualTo("VALIDATION_ERROR");
		JsonNode byDays = send(rep1Token, b, Map.of("validityDays", 30));
		assertThat(byDays.get("validUntil").asString()).isEqualTo("2026-12-09");
	}

	@Test
	void backdatedSentAtPutsTheFollowUpOnToday() throws Exception {
		String customerId = customer(rep1Token, "Backdate Co", "DE");
		String id = createDraft(rep1Token, draftWith(customerId, "inquiryReceivedAt", "2026-11-01", line("TON", "1", "900", null))).get("id").asString();

		JsonNode sent = send(rep1Token, id, Map.of("sentAt", "2026-11-03"));
		assertThat(sent.get("validUntil").asString()).isEqualTo("2026-11-10");
		assertThat(sent.get("nextFollowUpDate").asString()).isEqualTo("2026-11-09");
	}

	@Test
	void sentAtMustBeTodayOrUpToSevenDaysBack() throws Exception {
		String customerId = customer(rep1Token, "Window Co", "DE");
		String id = createDraft(rep1Token, draftWith(customerId, "inquiryReceivedAt", "2026-11-01", line("TON", "1", "900", null))).get("id").asString();

		for (String bad : List.of("2026-11-10", "2026-11-01")) {
			JsonNode err = api(400, "POST", "/api/quotes/" + id + "/send", Map.of("sentAt", bad, "validityDays", 30), rep1Token);
			assertThat(fields(err).has("sentAt")).as(bad).isTrue();
		}
		// The failed attempts changed nothing.
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("status").asString()).isEqualTo("DRAFT");
		send(rep1Token, id, Map.of("sentAt", "2026-11-02", "validityDays", 30));
	}

	@Test
	void enteredFollowUpMustBeBetweenTodayAndValidUntil() throws Exception {
		String customerId = customer(rep1Token, "Follow Co", "DE");
		String id = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();

		for (String bad : List.of("2026-11-08", "2026-11-17")) {
			JsonNode err = api(400, "POST", "/api/quotes/" + id + "/send", Map.of("nextFollowUpDate", bad), rep1Token);
			assertThat(fields(err).has("nextFollowUpDate")).as(bad).isTrue();
		}
		JsonNode ok = send(rep1Token, id, Map.of("nextFollowUpDate", "2026-11-16"));
		assertThat(ok.get("nextFollowUpDate").asString()).isEqualTo("2026-11-16");
	}

	@Test
	void sendingTwiceIsAnInvalidTransition() throws Exception {
		String customerId = customer(rep1Token, "Twice Co", "DE");
		String id = sentQuote(rep1Token, customerId, "1", "900").get("id").asString();
		assertThat(code(api(409, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token))).isEqualTo("INVALID_STATUS_TRANSITION");
	}

	// ------------------------------------------------------------------- tons and totals

	@Test
	void tonsConversionTotalsAndContainerEstimate() throws Exception {
		String customerId = customer(rep1Token, "Tons Co", "DE");
		JsonNode q = createDraft(rep1Token, draft(customerId,
				line("TON", "24.5", "900", null),
				line("KG", "5000", "1.20", "999"), // weight is ignored for KG
				line("ROLL", "400", "10", "25")));

		JsonNode lines = q.get("lines");
		assertThat(lines.get(0).get("estimatedTons").asString()).isEqualTo("24.500");
		assertThat(lines.get(1).get("estimatedTons").asString()).isEqualTo("5.000");
		assertThat(lines.get(1).path("unitWeightKg").isNull()).isTrue();
		assertThat(lines.get(2).get("estimatedTons").asString()).isEqualTo("10.000");
		assertThat(lines.get(2).get("tonsUnknown").asBoolean()).isFalse();
		assertThat(lines.get(0).get("lineTotal").asString()).isEqualTo("22050.00");
		assertThat(q.get("quoteTotal").asString()).isEqualTo("32050.00"); // 22050 + 6000 + 4000
		assertThat(q.get("totalTons").asString()).isEqualTo("39.500");
		assertThat(q.get("tonsIncomplete").asBoolean()).isFalse();
		assertThat(q.get("containerEstimate").asString()).isEqualTo("1.6");
	}

	@Test
	void containerEstimateForSixtyKnownTonsIsTwoPointFour() throws Exception {
		String customerId = customer(rep1Token, "Container Co", "DE");
		JsonNode q = createDraft(rep1Token, draft(customerId, line("TON", "60", "900", null)));
		assertThat(q.get("containerEstimate").asString()).isEqualTo("2.4");
	}

	@Test
	void aRollLineWithoutWeightMakesTheQuoteIncompleteAndCountsOnlyKnownTons() throws Exception {
		String customerId = customer(rep1Token, "Unknown Co", "DE");
		JsonNode q = createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null), line("ROLL", "400", "10", null)));

		assertThat(q.get("lines").get(1).path("estimatedTons").isNull()).isTrue();
		assertThat(q.get("lines").get(1).get("tonsUnknown").asBoolean()).isTrue();
		assertThat(q.get("tonsIncomplete").asBoolean()).isTrue();
		assertThat(q.get("totalTons").asString()).isEqualTo("10.000");
	}

	@Test
	void totalsSentByTheClientAreIgnoredAndOwnerIdToo() throws Exception {
		String customerId = customer(rep1Token, "Ignore Co", "DE");
		Map<String, Object> ln = line("TON", "10", "900", null);
		ln.put("lineTotal", "1.00");
		ln.put("estimatedTons", "99");
		Map<String, Object> body = draft(customerId, ln);
		body.put("quoteTotal", "1.00");
		body.put("totalTons", "999");
		body.put("status", "WON");
		body.put("ownerId", rep2.getId().toString());

		JsonNode q = createDraft(rep1Token, body);
		assertThat(q.get("quoteTotal").asString()).isEqualTo("9000.00");
		assertThat(q.get("totalTons").asString()).isEqualTo("10.000");
		assertThat(q.get("status").asString()).isEqualTo("DRAFT");
		assertThat(q.get("owner").get("id").asString()).isEqualTo(rep1.getId().toString());
	}

	@Test
	void updatingADraftRecomputesEverythingAndKeepsLineIdsStable() throws Exception {
		String customerId = customer(rep1Token, "Update Co", "DE");
		JsonNode q = createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null), line("TON", "5", "800", null)));
		String firstLine = q.get("lines").get(0).get("id").asString();

		Map<String, Object> body = draft(customerId, line("TON", "20", "900", null));
		body.put("version", q.get("version").asInt());
		JsonNode updated = api(200, "PUT", "/api/quotes/" + q.get("id").asString(), body, rep1Token);
		assertThat(updated.get("lines")).hasSize(1);
		assertThat(updated.get("lines").get(0).get("id").asString()).isEqualTo(firstLine);
		assertThat(updated.get("quoteTotal").asString()).isEqualTo("18000.00");
		assertThat(updated.get("version").asInt()).isGreaterThan(q.get("version").asInt());

		// A stale version is a conflict (optimistic locking).
		body.put("version", q.get("version").asInt());
		assertThat(code(api(409, "PUT", "/api/quotes/" + q.get("id").asString(), body, rep1Token))).isEqualTo("CONFLICT");
	}

	// ------------------------------------------------------------------------- limits

	@Test
	void pricesAboveTheUnitLimitAreRejectedButATryTonPriceOf40000IsAccepted() throws Exception {
		String de = customer(rep1Token, "Limit Co", "DE");
		String tr = customer(rep1Token, "Limit TR Co", "TR");

		JsonNode kg = api(400, "POST", "/api/quotes", draft(de, line("KG", "100", "150", null)), rep1Token);
		assertThat(fields(kg).has("lines[0].unitPrice")).isTrue();
		JsonNode ton = api(400, "POST", "/api/quotes", draft(de, line("TON", "10", "150000", null)), rep1Token);
		assertThat(fields(ton).has("lines[0].unitPrice")).isTrue();

		Map<String, Object> tryBody = draftWith(tr, "currency", "TRY", line("TON", "10", "40000", null));
		assertThat(createDraft(rep1Token, tryBody).get("quoteTotal").asString()).isEqualTo("400000.00");
	}

	@Test
	void aRollQuantityWithDecimalsIsRejected() throws Exception {
		String customerId = customer(rep1Token, "Roll Co", "DE");
		JsonNode err = api(400, "POST", "/api/quotes", draft(customerId, line("ROLL", "400.5", "10", "25")), rep1Token);
		assertThat(fields(err).has("lines[0].quantity")).isTrue();
	}

	@Test
	void unknownCustomerIs404AndBadEnumsAreRejected() throws Exception {
		// A missing customer is 404, the same as a customer of another rep (no existence probing).
		api(404, "POST", "/api/quotes", draft(java.util.UUID.randomUUID().toString(), line("TON", "1", "1", null)), rep1Token);
		String customerId = customer(rep1Token, "Enum Co", "DE");
		api(400, "POST", "/api/quotes", draftWith(customerId, "incoterm", "XYZ", line("TON", "1", "1", null)), rep1Token);
		api(400, "POST", "/api/quotes", draftWith(customerId, "currency", "GBP", line("TON", "1", "1", null)), rep1Token);
	}

	// ------------------------------------------------------------- send validations

	@Test
	void aLineWithoutSpecificationOrStructuredFieldCannotBeSent() throws Exception {
		String customerId = customer(rep1Token, "Spec Co", "DE");
		Map<String, Object> bare = line("TON", "10", "900", null);
		bare.remove("specification");
		String id = createDraft(rep1Token, draft(customerId, bare)).get("id").asString();

		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token)).has("lines[0].specification"))
				.isTrue();

		Map<String, Object> structured = new LinkedHashMap<>(bare);
		structured.put("diameterMm", "2.50");
		structured.put("zincGsm", 60);
		Map<String, Object> body = draft(customerId, structured);
		JsonNode updated = api(200, "PUT", "/api/quotes/" + id, body, rep1Token);
		assertThat(updated.get("lines").get(0).get("diameterMm").asString()).isEqualTo("2.50");
		send(rep1Token, id, Map.of());
	}

	@Test
	void aQuoteWithoutNamedPlaceCannotBeSentWhateverTheIncoterm() throws Exception {
		String customerId = customer(rep1Token, "Place Co", "DE");
		for (String incoterm : List.of("EXW", "FOB", "CIF", "DDP")) {
			Map<String, Object> body = draftWith(customerId, "incoterm", incoterm, line("TON", "1", "900", null));
			body.remove("namedPlace");
			String id = createDraft(rep1Token, body).get("id").asString();
			assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token)).has("namedPlace"))
					.as(incoterm).isTrue();
		}
	}

	@Test
	void placeDefaultsAreServedFromSettingsAndPrefillWorksForNewCustomers() throws Exception {
		JsonNode defaults = api(200, "GET", "/api/quotes/defaults", null, rep1Token);
		assertThat(defaults.get("defaultPlaces").get("EXW").asString()).isEqualTo("Fabrika");
		assertThat(defaults.get("defaultPlaces").get("FOB").asString()).isEqualTo("İzmir");
		assertThat(defaults.get("defaultPlaces").has("CIF")).isFalse();
		assertThat(defaults.get("defaultValidityDays").asInt()).isEqualTo(7);
		assertThat(defaults.get("tonsPerContainer").asString()).isEqualTo("25");

		String customerId = customer(rep1Token, "Fresh Co", "DE");
		JsonNode prefill = api(200, "GET", "/api/quotes/prefill?customerId=" + customerId, null, rep1Token);
		assertThat(prefill.path("currency").isNull()).isTrue();
		assertThat(prefill.path("namedPlace").isNull()).isTrue();
		assertThat(prefill.get("defaultPlaces").get("EXW").asString()).isEqualTo("Fabrika");

		// A manager changes a default: it is served at once; a rep cannot.
		api(403, "PUT", "/api/settings/quote.defaultPlace.FOB", Map.of("value", "Izmir port"), rep1Token);
		api(200, "PUT", "/api/settings/quote.defaultPlace.FOB", Map.of("value", "Izmir port"), managerToken);
		assertThat(api(200, "GET", "/api/quotes/defaults", null, rep1Token).get("defaultPlaces").get("FOB").asString())
				.isEqualTo("Izmir port");
		api(400, "PUT", "/api/settings/quote.defaultValidityDays", Map.of("value", "31"), managerToken);
		api(400, "PUT", "/api/settings/quote.tonsPerContainer", Map.of("value", "0"), managerToken);
	}

	@Test
	void settingsChangeTheValidityFollowUpAndContainerRules() throws Exception {
		api(200, "PUT", "/api/settings/quote.defaultValidityDays", Map.of("value", "10"), managerToken);
		api(200, "PUT", "/api/settings/quote.followUpBusinessDays", Map.of("value", "1"), managerToken);
		api(200, "PUT", "/api/settings/quote.tonsPerContainer", Map.of("value", "20"), managerToken);
		String customerId = customer(rep1Token, "Setting Co", "DE");
		JsonNode sent = sentQuote(rep1Token, customerId, "60", "900");
		assertThat(sent.get("validityDays").asInt()).isEqualTo(10);
		assertThat(sent.get("nextFollowUpDate").asString()).isEqualTo("2026-11-10");
		assertThat(sent.get("containerEstimate").asString()).isEqualTo("3.0");
	}

	@Test
	void cfrAndCifAreAcceptedAndFreightValidityIsOnlyAllowedOnFreightTerms() throws Exception {
		String customerId = customer(rep1Token, "Freight Co", "DE");
		for (String incoterm : List.of("EXW", "FCA", "FOB")) {
			Map<String, Object> body = draftWith(customerId, "incoterm", incoterm, line("TON", "1", "900", null));
			body.put("freightValidUntil", "2026-11-20");
			assertThat(fields(api(400, "POST", "/api/quotes", body, rep1Token)).has("freightValidUntil")).as(incoterm).isTrue();
		}
		Map<String, Object> cif = draftWith(customerId, "incoterm", "CIF", line("TON", "1", "900", null));
		cif.put("freightValidUntil", "2026-11-12");
		JsonNode draft = createDraft(rep1Token, cif);
		assertThat(draft.get("freightIncluded").asBoolean()).isTrue();
		assertThat(draft.get("freightExpired").asBoolean()).isFalse();
		String id = draft.get("id").asString();

		Map<String, Object> cfr = draftWith(customerId, "incoterm", "CFR", line("TON", "1", "900", null));
		assertThat(createDraft(rep1Token, cfr).get("freightIncluded").asBoolean()).isTrue();

		// freightValidUntil must not be before sentAt.
		Map<String, Object> early = draftWith(customerId, "incoterm", "CIF", line("TON", "1", "900", null));
		early.put("freightValidUntil", "2026-11-05");
		String earlyId = createDraft(rep1Token, early).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + earlyId + "/send", Map.of(), rep1Token)).has("freightValidUntil"))
				.isTrue();

		JsonNode sent = send(rep1Token, id, Map.of());
		assertThat(sent.get("freightExpired").asBoolean()).isFalse();
		// "Freight expired" appears in the lists once freightValidUntil < today; the status is unchanged.
		advanceDays(4); // 2026-11-13, freight valid until 2026-11-12, quote valid until 2026-11-16
		JsonNode row = api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items").get(0);
		assertThat(row.get("freightIncluded").asBoolean()).isTrue();
		assertThat(row.get("freightExpired").asBoolean()).isTrue();
		assertThat(row.get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void paymentTermsAndLeadTimeAreRequiredOnSend() throws Exception {
		String customerId = customer(rep1Token, "Payment Co", "DE");

		Map<String, Object> noAdvance = draft(customerId, line("TON", "1", "900", null));
		noAdvance.remove("advancePercent");
		noAdvance.remove("balanceMethod");
		String a = createDraft(rep1Token, noAdvance).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + a + "/send", Map.of(), rep1Token)).has("advancePercent")).isTrue();

		Map<String, Object> noBalance = draft(customerId, line("TON", "1", "900", null));
		noBalance.remove("balanceMethod");
		String b = createDraft(rep1Token, noBalance).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + b + "/send", Map.of(), rep1Token)).has("balanceMethod")).isTrue();

		// 100% advance: no balance method (400 when sent, also on save), leaving it empty is accepted.
		Map<String, Object> full = draftWith(customerId, "advancePercent", 100, line("TON", "1", "900", null));
		assertThat(fields(api(400, "POST", "/api/quotes", full, rep1Token)).has("balanceMethod")).isTrue();
		full.remove("balanceMethod");
		String c = createDraft(rep1Token, full).get("id").asString();
		send(rep1Token, c, Map.of());

		Map<String, Object> noLead = draft(customerId, line("TON", "1", "900", null));
		noLead.remove("leadTimeWeeksMin");
		noLead.remove("leadTimeWeeksMax");
		String d = createDraft(rep1Token, noLead).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + d + "/send", Map.of(), rep1Token)).has("leadTimeWeeksMin")).isTrue();

		Map<String, Object> reversed = draftWith(customerId, "leadTimeWeeksMin", 8, line("TON", "1", "900", null));
		assertThat(fields(api(400, "POST", "/api/quotes", reversed, rep1Token)).has("leadTimeWeeksMin")).isTrue();
	}

	@Test
	void tryIsOnlyAllowedForTurkishCustomersAndAQuoteWithoutLinesCannotBeSent() throws Exception {
		String de = customer(rep1Token, "Euro Co", "DE");
		String tr = customer(rep1Token, "Yerli A.Ş.", "TR");

		String bad = createDraft(rep1Token, draftWith(de, "currency", "TRY", line("TON", "1", "900", null))).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + bad + "/send", Map.of(), rep1Token)).has("currency")).isTrue();

		String good = createDraft(rep1Token, draftWith(tr, "currency", "TRY", line("TON", "1", "900", null))).get("id").asString();
		send(rep1Token, good, Map.of());

		String empty = createDraft(rep1Token, draft(de)).get("id").asString();
		assertThat(fields(api(400, "POST", "/api/quotes/" + empty + "/send", Map.of(), rep1Token)).has("lines")).isTrue();
	}

	// ---------------------------------------------------------- delete, prefill, duplicate

	@Test
	void aRepDeletesOnlyTheirOwnDraft() throws Exception {
		String customerId = customer(rep1Token, "Delete Co", "DE");
		String draftId = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		String sentId = sentQuote(rep1Token, customerId, "1", "900").get("id").asString();

		api(404, "DELETE", "/api/quotes/" + draftId, null, rep2Token);
		assertThat(code(api(409, "DELETE", "/api/quotes/" + sentId, null, rep1Token))).isEqualTo("INVALID_STATUS_TRANSITION");
		api(204, "DELETE", "/api/quotes/" + draftId, null, rep1Token);
		api(404, "GET", "/api/quotes/" + draftId, null, rep1Token);
		// Only a DRAFT is editable.
		assertThat(code(api(409, "PUT", "/api/quotes/" + sentId, draft(customerId, line("TON", "1", "900", null)), rep1Token)))
				.isEqualTo("QUOTE_NOT_EDITABLE");
	}

	@Test
	void prefillComesFromTheLatestSentQuoteTheCallerCanSee() throws Exception {
		String customerId = customer(rep1Token, "Prefill Co", "DE");
		Map<String, Object> first = draftWith(customerId, "currency", "EUR", line("TON", "1", "900", null));
		first.put("incoterm", "CIF");
		first.put("namedPlace", "Hamburg");
		first.put("advancePercent", 20);
		first.put("balanceMethod", "CAD_DP");
		first.put("paymentNote", "LC 90 days from B/L");
		String id1 = createDraft(rep1Token, first).get("id").asString();
		// A DRAFT is never a source.
		assertThat(api(200, "GET", "/api/quotes/prefill?customerId=" + customerId, null, rep1Token).path("currency").isNull()).isTrue();
		send(rep1Token, id1, Map.of());

		advanceDays(1);
		Map<String, Object> second = draftWith(customerId, "currency", "USD", line("TON", "1", "900", null));
		second.put("incoterm", "FOB");
		second.put("namedPlace", "Mersin");
		String id2 = createDraft(managerToken, second).get("id").asString();
		send(managerToken, id2, Map.of());

		// The manager's later quote is invisible to the owning rep, so rep1 still gets the first quote's terms.
		JsonNode own = api(200, "GET", "/api/quotes/prefill?customerId=" + customerId, null, rep1Token);
		assertThat(own.get("basedOnQuoteNo").asString()).isEqualTo("Q-2026-00001");
		assertThat(own.get("currency").asString()).isEqualTo("EUR");
		// Another rep cannot pre-fill from a customer that is not theirs: 404.
		api(404, "GET", "/api/quotes/prefill?customerId=" + customerId, null, rep2Token);

		JsonNode prefill = api(200, "GET", "/api/quotes/prefill?customerId=" + customerId, null, managerToken);
		assertThat(prefill.get("basedOnQuoteNo").asString()).isEqualTo("Q-2026-00002");
		assertThat(prefill.get("currency").asString()).isEqualTo("USD");
		assertThat(prefill.get("incoterm").asString()).isEqualTo("FOB");
		assertThat(prefill.get("namedPlace").asString()).isEqualTo("Mersin");
		assertThat(prefill.get("advancePercent").asInt()).isEqualTo(30);
		assertThat(prefill.get("balanceMethod").asString()).isEqualTo("LC_AT_SIGHT");

		api(404, "GET", "/api/quotes/prefill?customerId=" + java.util.UUID.randomUUID(), null, rep1Token);
	}

	@Test
	void duplicatingALostQuoteCreatesACleanDraftOwnedByTheCaller() throws Exception {
		String customerId = customer(rep1Token, "Dup Co", "DE");
		Map<String, Object> body = draft(customerId, line("TON", "10", "900", null), line("ROLL", "400", "10", "25"));
		body.put("incoterm", "CIF");
		body.put("freightValidUntil", "2026-11-20");
		body.put("paymentNote", "LC 90 days");
		String id = createDraft(rep1Token, body).get("id").asString();
		send(rep1Token, id, Map.of());
		Map<String, Object> lost = followUp("REJECTED", null);
		lost.put("lostReason", "PRICE");
		lost.put("competitorOrigin", "CN");
		followUp(rep1Token, id, lost);

		// A rep cannot duplicate another rep's quote (404); the owner can; so can a manager.
		api(404, "POST", "/api/quotes/" + id + "/duplicate", null, rep2Token);
		JsonNode copy = api(201, "POST", "/api/quotes/" + id + "/duplicate", null, rep1Token);
		JsonNode byManager = api(201, "POST", "/api/quotes/" + id + "/duplicate", null, managerToken);
		assertThat(byManager.get("owner").get("id").asString()).isEqualTo(manager.getId().toString());

		assertThat(copy.get("status").asString()).isEqualTo("DRAFT");
		assertThat(copy.get("quoteNo").asString()).isNotEqualTo(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("quoteNo").asString());
		assertThat(copy.get("revisionNo").asInt()).isEqualTo(1);
		assertThat(copy.get("lines")).hasSize(2);
		assertThat(copy.get("lines").get(1).get("estimatedTons").asString()).isEqualTo("10.000");
		assertThat(copy.get("quoteTotal").asString()).isEqualTo("13000.00");
		assertThat(copy.get("currency").asString()).isEqualTo("USD");
		assertThat(copy.get("incoterm").asString()).isEqualTo("CIF");
		assertThat(copy.get("namedPlace").asString()).isEqualTo("Izmir");
		assertThat(copy.get("advancePercent").asInt()).isEqualTo(30);
		assertThat(copy.get("paymentNote").asString()).isEqualTo("LC 90 days");
		assertThat(copy.get("leadTimeWeeksMin").asInt()).isEqualTo(4);
		for (String cleared : List.of("freightValidUntil", "sentAt", "validUntil", "nextFollowUpDate", "lostReason",
				"competitorOrigin", "wonTotal")) {
			assertThat(copy.path(cleared).isNull()).as(cleared).isTrue();
		}
		assertThat(copy.get("activities")).hasSize(1);
		assertThat(copy.get("activities").get(0).get("type").asString()).isEqualTo("SYSTEM");
		assertThat(copy.get("activities").get(0).get("note").asString()).startsWith("Şu tekliften kopyalandı: Q-2026-");
	}

	@Test
	void mustChangePasswordBlocksTheQuoteEndpoints() throws Exception {
		createUser("new@example.com", "New Rep", com.wiresales.user.Role.REP, PASSWORD, true);
		String token = accessToken("new@example.com", PASSWORD);
		assertThat(code(api(403, "GET", "/api/quotes/my-open", null, token))).isEqualTo("PASSWORD_CHANGE_REQUIRED");
		assertThat(code(api(403, "POST", "/api/customers", Map.of("name", "X Co", "countryCode", "DE"), token)))
				.isEqualTo("PASSWORD_CHANGE_REQUIRED");
	}
}
