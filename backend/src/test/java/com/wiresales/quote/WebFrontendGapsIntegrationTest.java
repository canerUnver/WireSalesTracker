package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Backend gaps G1 to G4, G6, G7, G10 and G12 of the web frontend spec. */
class WebFrontendGapsIntegrationTest extends AbstractQuoteIntegrationTest {

	private static List<String> numbers(JsonNode page) {
		return page.get("items").valueStream().map(n -> n.get("quoteNo").asString()).toList();
	}

	private String won(String token, String customerId) throws Exception {
		JsonNode sent = sentQuote(token, customerId, "10", "900");
		followUp(token, sent.get("id").asString(), followUp("ACCEPTED", null));
		return sent.get("id").asString();
	}

	/** createdAt comes from the test clock, so quotes created in one go would tie; move it a little. */
	private void tick() {
		clock.advance(java.time.Duration.ofSeconds(5));
	}

	private int total(String path, String token) throws Exception {
		return api(200, "GET", path, null, token).get("totalItems").asInt();
	}

	// ------------------------------------------------------------------ G2: /mine

	@Test
	void mineListsOwnQuotesInAllStatusesNewestFirstWithFilters() throws Exception {
		String celik = customer(rep1Token, "Çelik Tel", "TR");
		String acme = customer(rep1Token, "Acme GmbH", "DE");
		String theirs = customer(rep2Token, "Acme Other", "DE");
		String draftId = createDraft(rep1Token, draft(celik, line("TON", "1", "900", null))).get("id").asString();
		tick();
		JsonNode sent = sentQuote(rep1Token, acme, "10", "900");
		tick();
		String wonId = won(rep1Token, celik);
		sentQuote(rep2Token, theirs, "10", "900");

		JsonNode all = api(200, "GET", "/api/quotes/mine", null, rep1Token);
		assertThat(all.get("totalItems").asInt()).isEqualTo(3);
		assertThat(ids(all.get("items"))).containsExactly(wonId, sent.get("id").asString(), draftId);

		// Status: comma list and repeated parameter.
		assertThat(ids(api(200, "GET", "/api/quotes/mine?status=WON,DRAFT", null, rep1Token).get("items")))
				.containsExactly(wonId, draftId);
		assertThat(ids(api(200, "GET", "/api/quotes/mine?status=WON&status=SENT", null, rep1Token).get("items")))
				.containsExactly(wonId, sent.get("id").asString());
		api(400, "GET", "/api/quotes/mine?status=NOPE", null, rep1Token);

		// Customer, quote number (case-insensitive) and customer name (Turkish-safe).
		assertThat(ids(api(200, "GET", "/api/quotes/mine?customerId=" + celik, null, rep1Token).get("items")))
				.containsExactly(wonId, draftId);
		String no = sent.get("quoteNo").asString();
		assertThat(numbers(api(200, "GET", "/api/quotes/mine?q=" + no.toLowerCase(), null, rep1Token))).containsExactly(no);
		assertThat(total("/api/quotes/mine?q=celik", rep1Token)).isEqualTo(2);
		assertThat(total("/api/quotes/mine?q=ÇELIK", rep1Token)).isEqualTo(2);
		assertThat(total("/api/quotes/mine?q=acme gmbh", rep1Token)).isEqualTo(1);
		assertThat(total("/api/quotes/mine?q=__", rep1Token)).isZero();
		// Paging.
		JsonNode paged = api(200, "GET", "/api/quotes/mine?size=2&page=1", null, rep1Token);
		assertThat(paged.get("items")).hasSize(1);
		assertThat(paged.get("totalItems").asInt()).isEqualTo(3);

		// Never another rep's quotes; a manager's /mine is also only the manager's own.
		assertThat(total("/api/quotes/mine?customerId=" + theirs, rep1Token)).isZero();
		assertThat(total("/api/quotes/mine", managerToken)).isZero();
		api(401, "GET", "/api/quotes/mine", null, null);
	}

	@Test
	void mineHidesSupersededRevisionsUnlessAskedFor() throws Exception {
		String c = customer(rep1Token, "Rev Co", "DE");
		JsonNode first = sentQuote(rep1Token, c, "10", "900");
		api(201, "POST", "/api/quotes/" + first.get("id").asString() + "/revise",
				draft(c, line("TON", "10", "950", null)), rep1Token);
		assertThat(total("/api/quotes/mine", rep1Token)).isEqualTo(1);
		assertThat(total("/api/quotes/mine?status=SUPERSEDED", rep1Token)).isEqualTo(1);
	}

	// ------------------------------------------------------------------ G1 + G3: customerId and q on my-open and team

	@Test
	void myOpenAndTeamAcceptCustomerIdAndText() throws Exception {
		String a = customer(rep1Token, "Alpha Steel", "DE");
		String b = customer(rep1Token, "Beta Wire", "DE");
		String qa = sentQuote(rep1Token, a, "10", "900").get("id").asString();
		String qb = sentQuote(rep1Token, b, "10", "900").get("id").asString();
		String other = sentQuote(rep2Token, customer(rep2Token, "Alpha Rival", "DE"), "10", "900").get("id").asString();
		won(rep1Token, a); // not open, never in my-open

		assertThat(ids(api(200, "GET", "/api/quotes/my-open?customerId=" + a, null, rep1Token).get("items"))).containsExactly(qa);
		assertThat(ids(api(200, "GET", "/api/quotes/my-open?q=BETA", null, rep1Token).get("items"))).containsExactly(qb);
		assertThat(total("/api/quotes/my-open?q=alpha", rep1Token)).isEqualTo(1);

		assertThat(ids(api(200, "GET", "/api/quotes/team?customerId=" + a, null, managerToken).get("items")))
				.contains(qa).doesNotContain(qb, other);
		assertThat(total("/api/quotes/team?q=alpha&status=SENT", managerToken)).isEqualTo(2);
		api(403, "GET", "/api/quotes/team?q=alpha", null, rep1Token);
	}

	// ------------------------------------------------------------------ G12: product summary

	@Test
	void summaryHasTheFirstLinesProductAndTheNumberOfMoreLines() throws Exception {
		String c = customer(rep1Token, "Prod Co", "DE");
		Map<String, Object> second = line("TON", "2", "800", null);
		second.put("specification", "BWG 16");
		String id = createDraft(rep1Token, draft(c, line("TON", "1", "900", null), second)).get("id").asString();
		tick();
		String single = createDraft(rep1Token, draft(c, line("TON", "1", "900", null))).get("id").asString();

		JsonNode items = api(200, "GET", "/api/quotes/mine", null, rep1Token).get("items");
		for (JsonNode item : items.values()) {
			JsonNode p = item.get("productSummary");
			assertThat(p.get("category").asString()).isEqualTo("GALVANIZED_WIRE");
			assertThat(p.get("specification").asString()).isEqualTo("BWG 18, 60 gsm");
			assertThat(p.get("moreLines").asInt()).isEqualTo(item.get("id").asString().equals(id) ? 1 : 0);
		}
		assertThat(ids(items)).containsExactly(single, id);
	}

	// ------------------------------------------------------------------ G6: prefill

	@Test
	void prefillNamesTheQuoteItIsBasedOn() throws Exception {
		String c = customer(rep1Token, "Prefill Co", "DE");
		assertThat(api(200, "GET", "/api/quotes/prefill?customerId=" + c, null, rep1Token).get("basedOnQuoteId").isNull())
				.isTrue();
		JsonNode sent = sentQuote(rep1Token, c, "10", "900");
		JsonNode prefill = api(200, "GET", "/api/quotes/prefill?customerId=" + c, null, rep1Token);
		assertThat(prefill.get("basedOnQuoteId").asString()).isEqualTo(sent.get("id").asString());
		assertThat(prefill.get("basedOnQuoteNo").asString()).isEqualTo(sent.get("quoteNo").asString());
	}

	// ------------------------------------------------------------------ G7: expiring soon, G10: badges

	@Test
	void followUpsListExpiringSoonAndBadgesCountDueFollowUps() throws Exception {
		String c = customer(rep1Token, "Expiry Co", "DE");
		String soon = createDraft(rep1Token, draft(c, line("TON", "1", "900", null))).get("id").asString();
		send(rep1Token, soon, Map.of("validityDays", 2));
		String later = sentQuote(rep1Token, c, "10", "900").get("id").asString(); // valid 7 days
		sentQuote(rep2Token, customer(rep2Token, "Rival", "DE"), "10", "900");

		JsonNode lists = api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token);
		assertThat(ids(lists.get("expiringSoon"))).containsExactly(soon);
		assertThat(lists.get("due")).isEmpty();
		JsonNode badges = api(200, "GET", "/api/me/badges", null, rep1Token);
		assertThat(badges.get("dueFollowUps").asInt()).isZero();
		assertThat(badges.get("pendingApprovals").isNull()).isTrue();

		advanceDays(4); // follow-ups are due, "later" is 3 days from expiry, "soon" has expired
		lists = api(200, "GET", "/api/quotes/my-follow-ups", null, rep1Token);
		assertThat(ids(lists.get("due"))).contains(later);
		assertThat(ids(lists.get("expiringSoon"))).containsExactly(later);
		assertThat(api(200, "GET", "/api/me/badges", null, rep1Token).get("dueFollowUps").asInt())
				.isEqualTo(lists.get("due").size());

		JsonNode managerBadges = api(200, "GET", "/api/me/badges", null, managerToken);
		assertThat(managerBadges.get("dueFollowUps").asInt()).isZero();
		assertThat(managerBadges.get("pendingApprovals").asInt()).isZero();
		api(401, "GET", "/api/me/badges", null, null);
	}

	// ------------------------------------------------------------------ G4: customer browse

	@Test
	void customersBrowseWithTurkishSortPagingOwnerNameAndVisibility() throws Exception {
		for (String name : List.of("Zeta Co", "Çelik Co", "Cem Co", "Ömer Co", "Oz Co")) {
			customer(rep1Token, name, "TR");
		}
		customer(rep2Token, "Other Rep Co", "DE");

		JsonNode all = api(200, "GET", "/api/customers", null, rep1Token);
		assertThat(all.valueStream().map(n -> n.get("name").asString()).toList())
				.containsExactly("Cem Co", "Çelik Co", "Oz Co", "Ömer Co", "Zeta Co");
		assertThat(all.get(0).get("ownerName").asString()).isEqualTo("Can Rep");

		var result = run(req("GET", "/api/customers?size=2&page=1", null, rep1Token, "10.0.2.1"));
		assertThat(result.getResponse().getStatus()).isEqualTo(200);
		assertThat(result.getResponse().getHeader("X-Total-Count")).isEqualTo("5");
		assertThat(api(200, "GET", "/api/customers?size=2&page=1", null, rep1Token)).hasSize(2);
		assertThat(api(200, "GET", "/api/customers?size=2&page=2", null, rep1Token)).hasSize(1);
		assertThat(api(200, "GET", "/api/customers?size=2&page=9", null, rep1Token)).isEmpty();

		// A manager browses all customers; a one-character text still filters.
		JsonNode manager = api(200, "GET", "/api/customers?size=200", null, managerToken);
		assertThat(manager).hasSize(6);
		assertThat(manager.valueStream().filter(n -> n.get("name").asString().startsWith("Other"))
				.findFirst().orElseThrow().get("ownerName").asString()).isEqualTo("Deniz Rep");
		assertThat(api(200, "GET", "/api/customers?q=t", null, rep1Token)).hasSize(1);
		// ownerName is also on the single-customer response.
		assertThat(api(200, "GET", "/api/customers/" + all.get(0).get("id").asString(), null, rep1Token).get("ownerName")
				.asString()).isEqualTo("Can Rep");
	}
}
