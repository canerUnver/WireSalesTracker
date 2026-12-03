package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Lists that are paged or compared between runs must end their ORDER BY with the unique id, so rows with the same sort
 * values (same validity date, same creation time) keep a fixed order and pages never repeat or skip a row.
 */
class ListOrderingIntegrationTest extends AbstractQuoteIntegrationTest {

	@Test
	void quotesWithEqualSortValuesComeBackInIdOrderAndPagesDoNotOverlap() throws Exception {
		String customer = customer(rep1Token, "Tie Co", "DE");
		List<String> created = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			created.add(createDraft(rep1Token, draft(customer, line("TON", "1", "1000", null))).get("id").asString());
		}
		// Identical sort keys for every quote: only the id can tell them apart.
		jdbc.update("update quote set created_at = ?, valid_until = null, revision_no = 1",
				java.sql.Timestamp.from(clock.instant()));

		List<String> ascending = created.stream().sorted(Comparator.naturalOrder()).toList();
		// team: sentAt desc, created_at desc, id (ascending id for ties)
		assertThat(ids(api(200, "GET", "/api/quotes/team", null, managerToken).get("items"))).isEqualTo(ascending);
		// my-open: the same order
		assertThat(ids(api(200, "GET", "/api/quotes/my-open", null, rep1Token).get("items"))).isEqualTo(ascending);
		// mine: sentAt descending (all null here), created_at descending, then the same id order
		assertThat(ids(api(200, "GET", "/api/quotes/mine", null, rep1Token).get("items"))).isEqualTo(ascending);

		// Pages of 2 cover the six quotes exactly once.
		List<String> paged = new ArrayList<>();
		for (int page = 0; page < 3; page++) {
			paged.addAll(ids(api(200, "GET", "/api/quotes/team?page=" + page + "&size=2", null, managerToken).get("items")));
		}
		assertThat(paged).isEqualTo(ascending);
	}
}
