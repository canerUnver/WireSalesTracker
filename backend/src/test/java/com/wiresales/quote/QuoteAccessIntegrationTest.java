package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Who sees what: rep isolation, manager overview, team quotes, reassign, deactivation and quote numbers. */
class QuoteAccessIntegrationTest extends AbstractQuoteIntegrationTest {

	@Autowired
	QuoteNumberGenerator numbers;

	private static String code(JsonNode error) {
		return error.get("code").asString();
	}

	@Test
	void aRepGets404ForAnotherRepsQuoteWithTheSameBodyAsAMissingId() throws Exception {
		String customerId = customer(rep1Token, "Private Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();

		JsonNode other = api(404, "GET", "/api/quotes/" + id, null, rep2Token);
		JsonNode missing = api(404, "GET", "/api/quotes/" + UUID.randomUUID(), null, rep2Token);
		assertThat(code(other)).isEqualTo("NOT_FOUND");
		assertThat(other).isEqualTo(missing);

		// Every write path behaves the same way.
		Map<String, Object> body = draft(customerId, line("TON", "1", "900", null));
		for (JsonNode res : List.of(
				api(404, "PUT", "/api/quotes/" + id, body, rep2Token),
				api(404, "DELETE", "/api/quotes/" + id, null, rep2Token),
				api(404, "POST", "/api/quotes/" + id + "/send", Map.of(), rep2Token),
				api(404, "POST", "/api/quotes/" + id + "/follow-ups", followUp("NO_RESPONSE", "2026-11-12"), rep2Token),
				api(404, "POST", "/api/quotes/" + id + "/duplicate", null, rep2Token))) {
			assertThat(res).isEqualTo(missing);
		}
		api(200, "GET", "/api/quotes/" + id, null, rep1Token);
	}

	@Test
	void ownerIdFromTheClientIsIgnoredOnCreate() throws Exception {
		String customerId = customer(rep1Token, "Owner Co", "DE");
		Map<String, Object> body = draft(customerId, line("TON", "1", "900", null));
		body.put("ownerId", rep2.getId().toString());
		JsonNode q = createDraft(rep1Token, body);
		assertThat(q.get("owner").get("id").asString()).isEqualTo(rep1.getId().toString());
		assertThat(jdbc.queryForObject("select owner_id from quote where id = ?::uuid", UUID.class, q.get("id").asString()))
				.isEqualTo(rep1.getId());
	}

	@Test
	void aManagerReadsAllQuotesButOnlyTheOwnerChangesThem() throws Exception {
		String customerId = customer(rep1Token, "Mgr Read Co", "DE");
		JsonNode draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null)));
		String id = draft.get("id").asString();

		assertThat(api(200, "GET", "/api/quotes/" + id, null, managerToken).get("owner").get("fullName").asString())
				.isEqualTo("Can Rep");
		// Assumption: writes are owner-only, also for managers (the manager reassigns the quote first).
		assertThat(code(api(403, "POST", "/api/quotes/" + id + "/send", Map.of(), managerToken))).isEqualTo("FORBIDDEN");
		assertThat(code(api(403, "DELETE", "/api/quotes/" + id, null, managerToken))).isEqualTo("FORBIDDEN");
	}

	// --------------------------------------------------------------------- team quotes

	@Test
	void teamQuotesShowAllNonSupersededQuotesWithFiltersAndAreManagerOnly() throws Exception {
		String customerId = customer(rep1Token, "Team Co", "DE");
		String customer2 = customer(rep2Token, "Team Co 2", "DE");
		String rep1Draft = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();
		String rep1Sent = sentQuote(rep1Token, customerId, "10", "900").get("id").asString(); // valid until 11-16
		String rep2Sent = createDraft(rep2Token, draft(customer2, line("TON", "10", "900", null))).get("id").asString();
		send(rep2Token, rep2Sent, Map.of("validityDays", 3)); // valid until 11-12
		String rep2Won = sentQuote(rep2Token, customer2, "10", "900").get("id").asString();
		followUp(rep2Token, rep2Won, followUp("ACCEPTED", null));
		// A SUPERSEDED row (revisions are v1.1, so insert one directly) never appears.
		jdbc.update("update quote set status = 'SUPERSEDED' where id = ?::uuid", rep1Draft);
		String rep1Draft2 = createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("id").asString();

		JsonNode team = api(200, "GET", "/api/quotes/team?sort=validUntil", null, managerToken);
		assertThat(team.get("totalItems").asInt()).isEqualTo(4);
		// validUntil ascending, DRAFTs last.
		assertThat(ids(team.get("items"))).startsWith(rep2Sent).endsWith(rep1Draft2).doesNotContain(rep1Draft);
		assertThat(ids(team.get("items")).get(3)).isEqualTo(rep1Draft2);
		assertThat(team.get("items").get(0).get("owner").get("fullName").asString()).isEqualTo("Deniz Rep");

		assertThat(ids(api(200, "GET", "/api/quotes/team?ownerId=" + rep1.getId(), null, managerToken).get("items")))
				.containsExactly(rep1Sent, rep1Draft2);
		assertThat(ids(api(200, "GET", "/api/quotes/team?status=WON", null, managerToken).get("items"))).containsExactly(rep2Won);
		assertThat(ids(api(200, "GET", "/api/quotes/team?ownerId=" + rep2.getId() + "&status=SENT", null, managerToken)
				.get("items"))).containsExactly(rep2Sent);

		// Reps never get the team list, not even filtered to themselves.
		assertThat(code(api(403, "GET", "/api/quotes/team", null, rep1Token))).isEqualTo("FORBIDDEN");
		assertThat(code(api(403, "GET", "/api/quotes/team?ownerId=" + rep1.getId(), null, rep1Token))).isEqualTo("FORBIDDEN");
	}

	@Test
	void teamQuotesIncludeInactiveRepsWithTheirInactiveFlag() throws Exception {
		String customerId = customer(rep1Token, "Gone Co", "DE");
		sentQuote(rep1Token, customerId, "10", "900");
		api(200, "PATCH", "/api/users/" + rep1.getId(), Map.of("active", false), managerToken);
		JsonNode row = api(200, "GET", "/api/quotes/team?ownerId=" + rep1.getId(), null, managerToken).get("items").get(0);
		assertThat(row.get("owner").get("active").asBoolean()).isFalse();
	}

	// ------------------------------------------------------------ single-quote reassign

	@Test
	void aManagerReassignsOneQuoteAndARepCannot() throws Exception {
		// Rep 2 owns the customer; the manager quoted it and hands the quote over to the customer's owner.
		String customerId = customer(rep2Token, "Reassign Co", "DE");
		String id = sentQuote(managerToken, customerId, "10", "900").get("id").asString();

		assertThat(code(api(403, "POST", "/api/quotes/" + id + "/reassign", Map.of("ownerId", rep2.getId().toString()), rep1Token)))
				.isEqualTo("FORBIDDEN");
		// Reps get 403 even for a quote that is not theirs or does not exist: it is an action, not a record lookup.
		assertThat(code(api(403, "POST", "/api/quotes/" + UUID.randomUUID() + "/reassign",
				Map.of("ownerId", rep2.getId().toString()), rep2Token))).isEqualTo("FORBIDDEN");

		JsonNode moved = api(200, "POST", "/api/quotes/" + id + "/reassign", Map.of("ownerId", rep2.getId().toString()), managerToken);
		assertThat(moved.get("owner").get("id").asString()).isEqualTo(rep2.getId().toString());
		JsonNode last = moved.get("activities").get(moved.get("activities").size() - 1);
		assertThat(last.get("type").asString()).isEqualTo("REASSIGN");
		assertThat(last.get("userName").asString()).isEqualTo("The Boss");
		assertThat(last.get("note").asString()).isEqualTo("Devredildi: The Boss -> Deniz Rep");

		api(404, "GET", "/api/quotes/" + id, null, rep1Token);
		api(200, "GET", "/api/quotes/" + id, null, rep2Token);
		assertThat(ids(api(200, "GET", "/api/quotes/my-open", null, rep2Token).get("items"))).containsExactly(id);
		assertThat(api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items")).isEmpty();
		// The new owner can now work on it.
		followUp(rep2Token, id, followUp("NO_RESPONSE", "2026-11-13"));
	}

	@Test
	void reassigningAnOpenQuoteToARepWhoDoesNotOwnTheCustomerIsAConflict() throws Exception {
		String customerId = customer(rep1Token, "Mismatch Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		JsonNode err = api(409, "POST", "/api/quotes/" + id + "/reassign", Map.of("ownerId", rep2.getId().toString()), managerToken);
		assertThat(code(err)).isEqualTo("QUOTE_CUSTOMER_OWNER_MISMATCH");
		assertThat(err.get("details").get("customerOwnerId").asString()).isEqualTo(rep1.getId().toString());
		assertThat(owner(id)).isEqualTo(rep1.getId());

		// A closed quote is history: it may be reassigned freely.
		followUp(rep1Token, id, followUp("ACCEPTED", null));
		api(200, "POST", "/api/quotes/" + id + "/reassign", Map.of("ownerId", rep2.getId().toString()), managerToken);
		assertThat(owner(id)).isEqualTo(rep2.getId());
	}

	@Test
	void reassignNeedsAnActiveDifferentTargetAndAnExistingQuote() throws Exception {
		String customerId = customer(rep1Token, "Target Co", "DE");
		String id = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		api(200, "PATCH", "/api/users/" + rep2.getId(), Map.of("active", false), managerToken);

		for (UUID target : List.of(rep2.getId(), rep1.getId(), UUID.randomUUID())) {
			assertThat(code(api(400, "POST", "/api/quotes/" + id + "/reassign", Map.of("ownerId", target.toString()), managerToken)))
					.isEqualTo("INVALID_REASSIGN_TARGET");
		}
		api(404, "POST", "/api/quotes/" + UUID.randomUUID() + "/reassign", Map.of("ownerId", manager.getId().toString()), managerToken);
		api(400, "POST", "/api/quotes/" + id + "/reassign", Map.of(), managerToken);
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("owner").get("id").asString())
				.isEqualTo(rep1.getId().toString());
	}

	// ------------------------------------------------------------ reassign on deactivation

	@Test
	void deactivatingARepWithAReassignTargetMovesOnlyOpenQuotesAndWritesOneActivityEach() throws Exception {
		String customerId = customer(rep1Token, "Deactivate Co", "DE");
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
		String rep2Own = sentQuote(rep2Token, customer(rep2Token, "Rep2 Co", "DE"), "10", "900").get("id").asString();

		assertThat(api(200, "GET", "/api/users/" + rep1.getId() + "/open-quote-count", null, managerToken).get("count").asInt())
				.isEqualTo(3);

		// An inactive or unknown target fails the whole request: nothing changes.
		api(200, "PATCH", "/api/users/" + rep2.getId(), Map.of("active", false), managerToken);
		assertThat(code(api(400, "PATCH", "/api/users/" + rep1.getId(),
				Map.of("active", false, "reassignOpenQuotesTo", rep2.getId().toString()), managerToken)))
				.isEqualTo("INVALID_REASSIGN_TARGET");
		assertThat(users.findById(rep1.getId()).orElseThrow().isActive()).isTrue();
		assertThat(owner(sent)).isEqualTo(rep1.getId());
		api(200, "PATCH", "/api/users/" + rep2.getId(), Map.of("active", true), managerToken);

		JsonNode result = api(200, "PATCH", "/api/users/" + rep1.getId(),
				Map.of("active", false, "reassignOpenQuotesTo", rep2.getId().toString()), managerToken);
		assertThat(result.get("reassignedQuoteCount").asInt()).isEqualTo(3);
		assertThat(result.get("user").get("active").asBoolean()).isFalse();

		for (String moved : List.of(draft, sent, negotiating)) {
			assertThat(owner(moved)).as("open quote moves").isEqualTo(rep2.getId());
		}
		for (String kept : List.of(won, lost)) {
			assertThat(owner(kept)).as("closed quote keeps its owner").isEqualTo(rep1.getId());
		}
		assertThat(owner(rep2Own)).isEqualTo(rep2.getId());

		List<Map<String, Object>> reassigns = jdbc.queryForList(
				"select quote_id, user_id, note from quote_activity where type = 'REASSIGN' order by quote_id");
		assertThat(reassigns).hasSize(3);
		assertThat(reassigns.stream().map(r -> r.get("quote_id").toString()).collect(Collectors.toSet()))
				.isEqualTo(Set.of(draft, sent, negotiating));
		for (Map<String, Object> r : reassigns) {
			assertThat(r.get("user_id")).isEqualTo(manager.getId());
			assertThat(r.get("note")).isEqualTo("Devredildi: Can Rep -> Deniz Rep (kullanıcı devre dışı bırakıldı)");
		}

		// The old owner is locked out; the new owner works on the moved quote and sees the history.
		assertThat(code(api(401, "GET", "/api/quotes/my-open", null, rep1Token))).isEqualTo("ACCOUNT_DISABLED");
		JsonNode detail = api(200, "GET", "/api/quotes/" + sent, null, rep2Token);
		assertThat(detail.get("owner").get("fullName").asString()).isEqualTo("Deniz Rep");
		followUp(rep2Token, sent, followUp("NO_RESPONSE", "2026-11-13"));
		// The closed quotes still show the inactive rep (the app adds "(inactive)").
		JsonNode wonDetail = api(200, "GET", "/api/quotes/" + won, null, managerToken);
		assertThat(wonDetail.get("owner").get("active").asBoolean()).isFalse();
		assertThat(wonDetail.get("owner").get("fullName").asString()).isEqualTo("Can Rep");
		assertThat(api(200, "GET", "/api/users/" + rep1.getId() + "/open-quote-count", null, managerToken).get("count").asInt())
				.isZero();
	}

	@Test
	void deactivatingWithoutATargetLeavesTheQuotesWithTheUser() throws Exception {
		String customerId = customer(rep1Token, "Keep Co", "DE");
		String sent = sentQuote(rep1Token, customerId, "10", "900").get("id").asString();
		JsonNode result = api(200, "PATCH", "/api/users/" + rep1.getId(), Map.of("active", false), managerToken);
		assertThat(result.get("reassignedQuoteCount").asInt()).isZero();
		assertThat(owner(sent)).isEqualTo(rep1.getId());
		assertThat(jdbc.queryForObject("select count(*) from quote_activity where type = 'REASSIGN'", Integer.class)).isZero();
	}

	// ----------------------------------------------------------------- quote numbers

	@Test
	void quotesCreatedAtTheSameMomentGetDifferentNumbers() throws Exception {
		int threads = 12;
		ExecutorService pool = Executors.newFixedThreadPool(threads);
		try {
			List<Callable<String>> tasks = new ArrayList<>();
			for (int i = 0; i < threads; i++) {
				tasks.add(() -> numbers.next(2026));
			}
			Set<String> unique = new java.util.HashSet<>();
			for (Future<String> f : pool.invokeAll(tasks)) {
				unique.add(f.get());
			}
			assertThat(unique).hasSize(threads);
			assertThat(unique).allMatch(n -> n.matches("Q-2026-\\d{5}"));
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void quoteNumbersCountPerYear() throws Exception {
		String customerId = customer(rep1Token, "Year Co", "DE");
		assertThat(createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("quoteNo").asString())
				.isEqualTo("Q-2026-00001");
		assertThat(createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("quoteNo").asString())
				.isEqualTo("Q-2026-00002");
		// 2026-12-31 23:30 UTC is already 2027-01-01 in Istanbul.
		clock.set(java.time.Instant.parse("2026-12-31T23:30:00Z"));
		login();
		assertThat(createDraft(rep1Token, draft(customerId, line("TON", "1", "900", null))).get("quoteNo").asString())
				.isEqualTo("Q-2027-00001");
	}

	private UUID owner(String quoteId) {
		return jdbc.queryForObject("select owner_id from quote where id = ?::uuid", UUID.class, quoteId);
	}
}
