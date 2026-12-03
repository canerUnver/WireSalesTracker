package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** A customer belongs to exactly one rep: visibility, duplicates, quoting, manager reassign and deactivation. */
class CustomerOwnershipIntegrationTest extends AbstractQuoteIntegrationTest {

	private UUID quoteOwner(String quoteId) {
		return jdbc.queryForObject("select owner_id from quote where id = ?::uuid", UUID.class, quoteId);
	}

	private UUID customerOwner(String customerId) {
		return jdbc.queryForObject("select owner_id from customer where id = ?::uuid", UUID.class, customerId);
	}

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	// ------------------------------------------------------------------ visibility

	@Test
	void aRepSearchesOnlyOwnCustomersAndAManagerSearchesAll() throws Exception {
		String mine = customer(rep1Token, "Steel Alpha", "DE");
		customer(rep2Token, "Steel Beta", "DE");

		assertThat(ids(api(200, "GET", "/api/customers?q=steel", null, rep1Token))).containsExactly(mine);
		assertThat(api(200, "GET", "/api/customers?q=beta", null, rep1Token)).isEmpty();
		assertThat(api(200, "GET", "/api/customers?q=steel", null, managerToken)).hasSize(2);
	}

	@Test
	void aRepGets404WithTheMissingIdBodyForAnotherRepsCustomerOnEveryPath() throws Exception {
		String theirs = customer(rep1Token, "Private Co", "DE");
		JsonNode missing = api(404, "GET", "/api/customers/" + UUID.randomUUID(), null, rep2Token);
		assertThat(code(missing)).isEqualTo("NOT_FOUND");

		// read
		assertThat(api(404, "GET", "/api/customers/" + theirs, null, rep2Token)).isEqualTo(missing);
		// edit
		assertThat(api(404, "PATCH", "/api/customers/" + theirs, Map.of("name", "Hijacked"), rep2Token)).isEqualTo(missing);
		// quote creation with it
		Map<String, Object> body = draft(theirs, line("TON", "1", "900", null));
		assertThat(api(404, "POST", "/api/quotes", body, rep2Token)).isEqualTo(missing);
		// quote update: moving an own draft onto it
		String own = customer(rep2Token, "Own Co", "DE");
		String draftId = createDraft(rep2Token, draft(own, line("TON", "1", "900", null))).get("id").asString();
		assertThat(api(404, "PUT", "/api/quotes/" + draftId, body, rep2Token)).isEqualTo(missing);
		// pre-fill
		assertThat(api(404, "GET", "/api/quotes/prefill?customerId=" + theirs, null, rep2Token)).isEqualTo(missing);
		// reassign is a manager action
		assertThat(code(api(403, "POST", "/api/customers/" + theirs + "/reassign",
				Map.of("ownerId", rep2.getId().toString()), rep2Token))).isEqualTo("FORBIDDEN");

		assertThat(jdbc.queryForObject("select name from customer where id = ?::uuid", String.class, theirs))
				.isEqualTo("Private Co");
		api(200, "GET", "/api/customers/" + theirs, null, rep1Token);
	}

	@Test
	void aManagerSeesAndEditsAllCustomersAndOwnerIdCannotBeChangedThroughPatch() throws Exception {
		String id = customer(rep1Token, "Managed Co", "DE");
		assertThat(api(200, "GET", "/api/customers/" + id, null, managerToken).get("ownerId").asString())
				.isEqualTo(rep1.getId().toString());
		JsonNode edited = api(200, "PATCH", "/api/customers/" + id,
				Map.of("contactName", "Hans", "ownerId", rep2.getId().toString()), managerToken);
		assertThat(edited.get("contactName").asString()).isEqualTo("Hans");
		assertThat(customerOwner(id)).isEqualTo(rep1.getId());
	}

	// ------------------------------------------------------------------ duplicates

	@Test
	void aDuplicateUnderAnotherRepRevealsOnlyTheOwnerName() throws Exception {
		String theirs = customer(rep1Token, "Acme", "DE");

		JsonNode onCreate = api(409, "POST", "/api/customers", Map.of("name", "ACME GmbH", "countryCode", "DE"), rep2Token);
		assertThat(code(onCreate)).isEqualTo("DUPLICATE_CUSTOMER");
		assertThat(onCreate.get("details").propertyNames()).containsExactly("ownerName");
		assertThat(onCreate.get("details").get("ownerName").asString()).isEqualTo("Can Rep");
		assertThat(onCreate.toString()).doesNotContain(theirs);

		String mine = customer(rep2Token, "Other", "DE");
		JsonNode onRename = api(409, "PATCH", "/api/customers/" + mine, Map.of("name", "acme"), rep2Token);
		assertThat(code(onRename)).isEqualTo("DUPLICATE_CUSTOMER");
		assertThat(onRename.get("details").propertyNames()).containsExactly("ownerName");
		assertThat(onRename.toString()).doesNotContain(theirs);

		// Under the same rep the existing id is returned; so for a manager.
		JsonNode own = api(409, "POST", "/api/customers", Map.of("name", "Acme", "countryCode", "DE"), rep1Token);
		assertThat(own.get("details").get("existingCustomerId").asString()).isEqualTo(theirs);
		JsonNode byManager = api(409, "POST", "/api/customers", Map.of("name", "Acme", "countryCode", "DE"), managerToken);
		assertThat(byManager.get("details").get("existingCustomerId").asString()).isEqualTo(theirs);
	}

	// ------------------------------------------------------------------ manager reassigns a customer

	@Test
	void reassigningACustomerMovesItsOpenQuotesOnlyAndWritesOneActivityEach() throws Exception {
		String customerId = customer(rep1Token, "Move Co", "DE");
		String draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		String sent = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		String negotiating = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, negotiating, followUp("QUESTIONS", "2026-11-12"));
		String won = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		followUp(rep1Token, won, followUp("ACCEPTED", null));
		String lost = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		Map<String, Object> reject = followUp("REJECTED", null);
		reject.put("lostReason", "PRICE");
		followUp(rep1Token, lost, reject);
		String otherCustomerQuote = sentQuote(rep1Token, customer(rep1Token, "Stay Co", "DE"), "10", "900").get("id").asString();

		JsonNode result = api(200, "POST", "/api/customers/" + customerId + "/reassign",
				Map.of("ownerId", rep2.getId().toString()), managerToken);
		assertThat(result.get("movedQuoteCount").asInt()).isEqualTo(3);
		assertThat(result.get("customer").get("ownerId").asString()).isEqualTo(rep2.getId().toString());
		assertThat(customerOwner(customerId)).isEqualTo(rep2.getId());

		for (String moved : List.of(draft, sent, negotiating)) {
			assertThat(quoteOwner(moved)).as("open quote moves").isEqualTo(rep2.getId());
		}
		for (String kept : List.of(won, lost, otherCustomerQuote)) {
			assertThat(quoteOwner(kept)).isEqualTo(rep1.getId());
		}
		List<Map<String, Object>> reassigns = jdbc.queryForList(
				"select quote_id, user_id, note from quote_activity where type = 'REASSIGN'");
		assertThat(reassigns).hasSize(3);
		assertThat(reassigns.stream().map(r -> r.get("quote_id").toString()).collect(Collectors.toSet()))
				.isEqualTo(Set.of(draft, sent, negotiating));
		for (Map<String, Object> r : reassigns) {
			assertThat(r.get("user_id")).isEqualTo(manager.getId());
			assertThat(r.get("note")).isEqualTo("Devredildi: Can Rep -> Deniz Rep (müşteri devredildi)");
		}

		// Visibility follows the owner.
		api(404, "GET", "/api/customers/" + customerId, null, rep1Token);
		api(200, "GET", "/api/customers/" + customerId, null, rep2Token);
		assertThat(api(200, "GET", "/api/customers?q=move", null, rep1Token)).isEmpty();
		followUp(rep2Token, sent, followUp("NO_RESPONSE", "2026-11-13"));
		createDraft(rep2Token, draft(customerId, line("TON", "1", "900", null)));
		api(404, "POST", "/api/quotes", draft(customerId, line("TON", "1", "900", null)), rep1Token);
	}

	@Test
	void customerReassignIsManagerOnlyAndNeedsAnActiveDifferentTarget() throws Exception {
		String id = customer(rep1Token, "Target Co", "DE");
		String path = "/api/customers/" + id + "/reassign";
		assertThat(code(api(403, "POST", path, Map.of("ownerId", rep2.getId().toString()), rep1Token))).isEqualTo("FORBIDDEN");
		assertThat(code(api(403, "POST", "/api/customers/" + UUID.randomUUID() + "/reassign",
				Map.of("ownerId", rep2.getId().toString()), rep2Token))).isEqualTo("FORBIDDEN");

		api(200, "PATCH", "/api/users/" + rep2.getId(), Map.of("active", false), managerToken);
		for (UUID target : List.of(rep2.getId(), rep1.getId(), UUID.randomUUID())) {
			assertThat(code(api(400, "POST", path, Map.of("ownerId", target.toString()), managerToken)))
					.isEqualTo("INVALID_REASSIGN_TARGET");
		}
		api(400, "POST", path, Map.of(), managerToken);
		api(404, "POST", "/api/customers/" + UUID.randomUUID() + "/reassign", Map.of("ownerId", manager.getId().toString()),
				managerToken);
		api(401, "POST", path, Map.of("ownerId", manager.getId().toString()), null);
		assertThat(customerOwner(id)).isEqualTo(rep1.getId());
	}

	// ------------------------------------------------------------------ deactivation

	@Test
	void deactivationWithATargetMovesCustomersAndTheirOpenQuotes() throws Exception {
		String c1 = customer(rep1Token, "Deact One", "DE");
		String c2 = customer(rep1Token, "Deact Two", "DE");
		String open1 = sentQuote(rep1Token, c1, "10", "900").get("id").asString();
		String open2 = createDraft(rep1Token, draft(c2, line("TON", "1", "900", null))).get("id").asString();
		String won = sentQuote(rep1Token, c1, "10", "900").get("id").asString();
		followUp(rep1Token, won, followUp("ACCEPTED", null));
		String rep2Customer = customer(rep2Token, "Rep2 Own", "DE");

		JsonNode result = api(200, "PATCH", "/api/users/" + rep1.getId(),
				Map.of("active", false, "reassignOpenQuotesTo", rep2.getId().toString()), managerToken);
		assertThat(result.get("reassignedQuoteCount").asInt()).isEqualTo(2);

		assertThat(customerOwner(c1)).isEqualTo(rep2.getId());
		assertThat(customerOwner(c2)).isEqualTo(rep2.getId());
		assertThat(customerOwner(rep2Customer)).isEqualTo(rep2.getId());
		assertThat(quoteOwner(open1)).isEqualTo(rep2.getId());
		assertThat(quoteOwner(open2)).isEqualTo(rep2.getId());
		assertThat(quoteOwner(won)).as("closed quote keeps its owner").isEqualTo(rep1.getId());
		assertThat(jdbc.queryForObject("select count(*) from quote_activity where type = 'REASSIGN'", Integer.class))
				.isEqualTo(2);
		assertThat(api(200, "GET", "/api/customers?q=deact", null, rep2Token)).hasSize(2);
	}

	@Test
	void deactivationWithoutATargetLeavesCustomersWithTheInactiveOwnerVisibleToTheManager() throws Exception {
		String c = customer(rep1Token, "Orphan Co", "DE");
		api(200, "PATCH", "/api/users/" + rep1.getId(), Map.of("active", false), managerToken);
		assertThat(customerOwner(c)).isEqualTo(rep1.getId());
		assertThat(api(200, "GET", "/api/customers?q=orphan", null, managerToken)).hasSize(1);
		assertThat(api(200, "GET", "/api/customers?q=orphan", null, rep2Token)).isEmpty();
		api(404, "GET", "/api/customers/" + c, null, rep2Token);
	}
}
