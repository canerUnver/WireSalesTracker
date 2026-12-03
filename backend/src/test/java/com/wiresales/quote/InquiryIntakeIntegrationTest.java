package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Inquiry date and source on the quote, NOT_QUOTED, customer source and the lead lifecycle. */
class InquiryIntakeIntegrationTest extends AbstractQuoteIntegrationTest {

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	private JsonNode createWith(String token, String customerId, String key, Object value) throws Exception {
		return createDraft(token, draftWith(customerId, key, value, line("TON", "10", "900", null)));
	}

	// ---------------------------------------------------------------- inquiry date and source

	@Test
	void inquiryDateDefaultsToTodayAndIsLimitedToTheLastFourteenDays() throws Exception {
		String customerId = customer(rep1Token, "Inquiry Co", "DE");
		assertThat(createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null))).get("inquiryReceivedAt")
				.asString()).isEqualTo("2026-11-09");
		assertThat(createWith(rep1Token, customerId, "inquiryReceivedAt", "2026-10-26").get("inquiryReceivedAt").asString())
				.isEqualTo("2026-10-26"); // exactly 14 days back
		for (String bad : List.of("2026-10-25", "2026-11-10")) {
			JsonNode error = api(400, "POST", "/api/quotes",
					draftWith(customerId, "inquiryReceivedAt", bad, line("TON", "10", "900", null)), rep1Token);
			assertThat(error.get("details").get("fields").has("inquiryReceivedAt")).as(bad).isTrue();
		}
	}

	@Test
	void updateKeepsTheInquiryDateWhenOmittedAndChecksItAgainstTheCreationDay() throws Exception {
		String customerId = customer(rep1Token, "Inquiry Update", "DE");
		JsonNode created = createWith(rep1Token, customerId, "inquiryReceivedAt", "2026-11-03");
		String id = created.get("id").asString();
		JsonNode same = api(200, "PUT", "/api/quotes/" + id, draft(customerId, line("TON", "10", "900", null)), rep1Token);
		assertThat(same.get("inquiryReceivedAt").asString()).isEqualTo("2026-11-03");
		JsonNode moved = api(200, "PUT", "/api/quotes/" + id,
				draftWith(customerId, "inquiryReceivedAt", "2026-11-05", line("TON", "10", "900", null)), rep1Token);
		assertThat(moved.get("inquiryReceivedAt").asString()).isEqualTo("2026-11-05");
		api(400, "PUT", "/api/quotes/" + id,
				draftWith(customerId, "inquiryReceivedAt", "2026-10-20", line("TON", "10", "900", null)), rep1Token);
	}

	@Test
	void sourceAndDetailAreStoredAndSurviveARevision() throws Exception {
		String customerId = customer(rep1Token, "Source Co", "DE");
		Map<String, Object> body = draftWith(customerId, "source", "FAIR", line("TON", "10", "900", null));
		body.put("sourceDetail", "Fair Verona 2026");
		body.put("inquiryReceivedAt", "2026-11-06");
		JsonNode draft = createDraft(rep1Token, body);
		assertThat(draft.get("source").asString()).isEqualTo("FAIR");
		assertThat(draft.get("sourceDetail").asString()).isEqualTo("Fair Verona 2026");
		String id = draft.get("id").asString();
		send(rep1Token, id, Map.of());

		Map<String, Object> revision = draft(customerId, line("TON", "10", "850", null));
		JsonNode r2 = api(201, "POST", "/api/quotes/" + id + "/revise", revision, rep1Token);
		assertThat(r2.get("source").asString()).isEqualTo("FAIR");
		assertThat(r2.get("inquiryReceivedAt").asString()).isEqualTo("2026-11-06");

		api(400, "POST", "/api/quotes", draftWith(customerId, "source", "TV_ADVERT", line("TON", "10", "900", null)), rep1Token);
		api(400, "POST", "/api/quotes",
				draftWith(customerId, "sourceDetail", "x".repeat(101), line("TON", "10", "900", null)), rep1Token);
	}

	@Test
	void customerKeepsItsFirstSource() throws Exception {
		JsonNode c = api(201, "POST", "/api/customers",
				Map.of("name", "Fair Customer", "countryCode", "DE", "source", "FAIR", "sourceDetail", "Fair Dusseldorf"),
				rep1Token);
		assertThat(c.get("source").asString()).isEqualTo("FAIR");
		assertThat(c.get("sourceDetail").asString()).isEqualTo("Fair Dusseldorf");
	}

	// ---------------------------------------------------------------- NOT_QUOTED

	@Test
	void notQuotedClosesADraftForever() throws Exception {
		String customerId = customer(rep1Token, "Not Quoted Co", "DE");
		String id = createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null))).get("id").asString();

		api(400, "POST", "/api/quotes/" + id + "/not-quoted", Map.of(), rep1Token);
		assertThat(code(api(400, "POST", "/api/quotes/" + id + "/not-quoted", Map.of("reason", "OTHER"), rep1Token)))
				.isEqualTo("VALIDATION_ERROR");
		api(404, "POST", "/api/quotes/" + id + "/not-quoted", Map.of("reason", "CAPACITY"), rep2Token);

		JsonNode done = api(200, "POST", "/api/quotes/" + id + "/not-quoted",
				Map.of("reason", "SPEC_NOT_PRODUCED", "note", "6 mm mesh not made"), rep1Token);
		assertThat(done.get("status").asString()).isEqualTo("NOT_QUOTED");
		assertThat(done.get("notQuotedReason").asString()).isEqualTo("SPEC_NOT_PRODUCED");
		assertThat(done.get("notQuotedNote").asString()).isEqualTo("6 mm mesh not made");
		JsonNode last = done.get("activities").get(done.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("STATUS_CHANGE");
		assertThat(last.get("toStatus").asString()).isEqualTo("NOT_QUOTED");

		// Terminal: no edit, send, second close, revise or delete.
		assertThat(code(api(409, "PUT", "/api/quotes/" + id, draft(customerId, line("TON", "10", "900", null)), rep1Token)))
				.isEqualTo("QUOTE_NOT_EDITABLE");
		assertThat(code(api(409, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token)))
				.isEqualTo("INVALID_STATUS_TRANSITION");
		api(409, "POST", "/api/quotes/" + id + "/not-quoted", Map.of("reason", "CAPACITY"), rep1Token);
		api(409, "DELETE", "/api/quotes/" + id, null, rep1Token);

		// Not in the open lists; in Team quotes only with the status filter.
		assertThat(ids(api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items"))).doesNotContain(id);
		assertThat(ids(api(200, "GET", "/api/quotes/team", null, managerToken).get("items"))).doesNotContain(id);
		assertThat(ids(api(200, "GET", "/api/quotes/team?status=NOT_QUOTED", null, managerToken).get("items")))
				.containsExactly(id);
	}

	@Test
	void aSentQuoteCannotBeMarkedNotQuotedAndTheManagerMayCloseADraft() throws Exception {
		String customerId = customer(rep1Token, "Not Quoted Sent", "DE");
		String sentId = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		assertThat(code(api(409, "POST", "/api/quotes/" + sentId + "/not-quoted", Map.of("reason", "CAPACITY"), rep1Token)))
				.isEqualTo("INVALID_STATUS_TRANSITION");
		String draftId = createDraft(rep1Token, draft(customerId, line("TON", "10", "900", null))).get("id").asString();
		assertThat(api(200, "POST", "/api/quotes/" + draftId + "/not-quoted", Map.of("reason", "CUSTOMER_RISK"), managerToken)
				.get("status").asString()).isEqualTo("NOT_QUOTED");
	}

	// ---------------------------------------------------------------- leads

	private JsonNode lead(String token, String company, String country) throws Exception {
		Map<String, Object> body = new java.util.LinkedHashMap<>();
		body.put("companyName", company);
		if (country != null) {
			body.put("countryCode", country);
		}
		body.put("contactName", "Anna");
		body.put("contactEmail", "anna@example.com");
		body.put("productInterest", "Welded mesh panels");
		body.put("source", "FAIR");
		body.put("sourceDetail", "Fair Verona 2026");
		return api(201, "POST", "/api/leads", body, token);
	}

	@Test
	void leadsAreOwnedAndScopedToTheRep() throws Exception {
		JsonNode a = lead(rep1Token, "Lead One", "DE");
		JsonNode b = lead(rep2Token, "Lead Two", "FR");
		assertThat(a.get("ownerId").asString()).isEqualTo(rep1.getId().toString());
		assertThat(a.get("status").asString()).isEqualTo("OPEN");
		assertThat(a.get("source").asString()).isEqualTo("FAIR");

		assertThat(ids(api(200, "GET", "/api/leads", null, rep1Token).get("items"))).containsExactly(a.get("id").asString());
		assertThat(ids(api(200, "GET", "/api/leads", null, managerToken).get("items")))
				.containsExactlyInAnyOrder(a.get("id").asString(), b.get("id").asString());
		assertThat(ids(api(200, "GET", "/api/leads?ownerId=" + rep2.getId(), null, managerToken).get("items")))
				.containsExactly(b.get("id").asString());
		api(403, "GET", "/api/leads?ownerId=" + rep2.getId(), null, rep1Token);
		api(404, "GET", "/api/leads/" + b.get("id").asString(), null, rep1Token);
		api(404, "PATCH", "/api/leads/" + b.get("id").asString(), Map.of("note", "x"), rep1Token);
		api(404, "POST", "/api/leads/" + b.get("id").asString() + "/discard", Map.of("reason", "x"), rep1Token);
		api(400, "POST", "/api/leads", Map.of("companyName", "  "), rep1Token);
		api(400, "POST", "/api/leads", Map.of("companyName", "Bad", "countryCode", "ZZ"), rep1Token);
		api(400, "POST", "/api/leads", Map.of("companyName", "Bad", "contactEmail", "nope"), rep1Token);
		api(400, "POST", "/api/leads", Map.of("companyName", "Bad", "nextFollowUpDate", "2026-11-01"), rep1Token);
	}

	@Test
	void leadListFiltersByStatusAndOverdue() throws Exception {
		JsonNode a = lead(rep1Token, "Overdue Lead", "DE");
		JsonNode b = lead(rep1Token, "Fresh Lead", "DE");
		jdbc.update("update lead set next_follow_up_date = ? where id = ?::uuid", TODAY.minusDays(2), a.get("id").asString());
		jdbc.update("update lead set next_follow_up_date = ? where id = ?::uuid", TODAY.plusDays(2), b.get("id").asString());
		assertThat(ids(api(200, "GET", "/api/leads?overdue=true", null, rep1Token).get("items")))
				.containsExactly(a.get("id").asString());
		assertThat(api(200, "GET", "/api/leads/" + a.get("id").asString(), null, rep1Token).get("overdue").asBoolean()).isTrue();
		api(200, "POST", "/api/leads/" + b.get("id").asString() + "/discard", Map.of("reason", "No budget"), rep1Token);
		assertThat(ids(api(200, "GET", "/api/leads?status=OPEN", null, rep1Token).get("items")))
				.containsExactly(a.get("id").asString());
		assertThat(ids(api(200, "GET", "/api/leads?status=DISCARDED", null, rep1Token).get("items")))
				.containsExactly(b.get("id").asString());
	}

	@Test
	void patchChangesGivenFieldsAndBlankClears() throws Exception {
		String id = lead(rep1Token, "Patch Lead", "DE").get("id").asString();
		JsonNode patched = api(200, "PATCH", "/api/leads/" + id,
				Map.of("note", "Call after the fair", "productInterest", " ", "nextFollowUpDate", "2026-11-20"), rep1Token);
		assertThat(patched.get("note").asString()).isEqualTo("Call after the fair");
		assertThat(patched.get("productInterest").isNull()).isTrue();
		assertThat(patched.get("companyName").asString()).isEqualTo("Patch Lead");
		assertThat(patched.get("nextFollowUpDate").asString()).isEqualTo("2026-11-20");
		api(400, "PATCH", "/api/leads/" + id, Map.of("companyName", " "), rep1Token);
		api(409, "PATCH", "/api/leads/" + id, Map.of("note", "x", "version", 99), rep1Token);
	}

	@Test
	void convertCreatesTheCustomerForTheLeadOwnerWithTheSource() throws Exception {
		String id = lead(rep1Token, "Convert Lead GmbH", "DE").get("id").asString();
		JsonNode converted = api(200, "POST", "/api/leads/" + id + "/convert", null, managerToken); // manager converts
		JsonNode customer = converted.get("customer");
		assertThat(customer.get("name").asString()).isEqualTo("Convert Lead GmbH");
		assertThat(customer.get("ownerId").asString()).isEqualTo(rep1.getId().toString());
		assertThat(customer.get("source").asString()).isEqualTo("FAIR");
		assertThat(customer.get("sourceDetail").asString()).isEqualTo("Fair Verona 2026");
		assertThat(customer.get("contactEmail").asString()).isEqualTo("anna@example.com");
		JsonNode lead = converted.get("lead");
		assertThat(lead.get("status").asString()).isEqualTo("CONVERTED");
		assertThat(lead.get("convertedCustomerId").asString()).isEqualTo(customer.get("id").asString());
		// The rep can search and quote the new customer.
		assertThat(api(200, "GET", "/api/customers?q=convert", null, rep1Token)).hasSize(1);
		// Converted leads are final.
		assertThat(code(api(409, "POST", "/api/leads/" + id + "/convert", null, rep1Token))).isEqualTo("LEAD_NOT_OPEN");
		api(409, "POST", "/api/leads/" + id + "/discard", Map.of("reason", "x"), rep1Token);
		api(409, "PATCH", "/api/leads/" + id, Map.of("note", "x"), rep1Token);
	}

	@Test
	void convertNeedsACountryAndKeepsTheLeadOpenOnADuplicateCustomer() throws Exception {
		String noCountry = lead(rep1Token, "No Country Lead", null).get("id").asString();
		assertThat(api(400, "POST", "/api/leads/" + noCountry + "/convert", null, rep1Token).get("details").get("fields")
				.has("countryCode")).isTrue();

		customer(rep2Token, "Taken Buyer", "DE");
		String dup = lead(rep1Token, "Taken Buyer GmbH", "DE").get("id").asString();
		assertThat(code(api(409, "POST", "/api/leads/" + dup + "/convert", null, rep1Token))).isEqualTo("DUPLICATE_CUSTOMER");
		assertThat(api(200, "GET", "/api/leads/" + dup, null, rep1Token).get("status").asString()).isEqualTo("OPEN");
	}

	@Test
	void discardNeedsAReasonAndReassignIsManagerOnly() throws Exception {
		String id = lead(rep1Token, "Discard Lead", "DE").get("id").asString();
		api(400, "POST", "/api/leads/" + id + "/discard", Map.of(), rep1Token);
		api(400, "POST", "/api/leads/" + id + "/discard", Map.of("reason", " "), rep1Token);

		api(403, "POST", "/api/leads/" + id + "/reassign", Map.of("ownerId", rep2.getId().toString()), rep1Token);
		assertThat(code(api(400, "POST", "/api/leads/" + id + "/reassign", Map.of("ownerId", rep1.getId().toString()),
				managerToken))).isEqualTo("INVALID_REASSIGN_TARGET");
		JsonNode moved = api(200, "POST", "/api/leads/" + id + "/reassign", Map.of("ownerId", rep2.getId().toString()),
				managerToken);
		assertThat(moved.get("ownerId").asString()).isEqualTo(rep2.getId().toString());
		api(404, "GET", "/api/leads/" + id, null, rep1Token);

		JsonNode discarded = api(200, "POST", "/api/leads/" + id + "/discard", Map.of("reason", "Wrong product range"),
				rep2Token);
		assertThat(discarded.get("status").asString()).isEqualTo("DISCARDED");
		assertThat(discarded.get("discardReason").asString()).isEqualTo("Wrong product range");
		assertThat(code(api(409, "POST", "/api/leads/" + id + "/reassign", Map.of("ownerId", rep1.getId().toString()),
				managerToken))).isEqualTo("LEAD_NOT_OPEN");
	}
}
