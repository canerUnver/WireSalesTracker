package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** The SQL paging (ICU tr_icu + uuid_java_order) must give exactly the order the old Java Collator sort gave. */
class CustomerOrderIntegrationTest extends AbstractQuoteIntegrationTest {

	private record Row(String id, String name) {
	}

	private List<Row> fetch(String query) throws Exception {
		JsonNode items = api(200, "GET", "/api/customers" + query, null, managerToken);
		List<Row> rows = new ArrayList<>();
		items.forEach(n -> rows.add(new Row(n.get("id").asString(), n.get("name").asString())));
		return rows;
	}

	@Test
	void turkishNameOrderWithUuidTieBreakEqualsTheJavaCollatorSort() throws Exception {
		String[] names = { "Zeta", "Çelik", "Cem", "Ömer", "Oz", "Ilık", "Işık", "Iğdır", "İpek",
				"Ince", "Tie Co", "Alpha Beta", "AlphaBetaa", "Alpha 2 Beta", "Beta Sp. z o", "Beta Spa", "Beta S&P 1" };
		for (String n : names) {
			customer(rep1Token, n, "TR");
		}
		// Same name in many countries: the order inside the tie is the id order of java.util.UUID.
		for (String country : List.of("DE", "FR", "IT", "ES", "PL", "NL", "BE", "AT", "CZ", "RO", "HU", "BG")) {
			customer(rep2Token, "Tie Co", country);
		}
		List<Row> sql = fetch("?size=200");
		Collator turkish = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
		List<Row> java = new ArrayList<>(sql);
		java.sort(Comparator.comparing(Row::name, turkish).thenComparing(r -> UUID.fromString(r.id())));
		assertThat(sql).hasSize(names.length + 12);
		assertThat(sql).isEqualTo(java);
	}

	@Test
	void pagesAreConsecutiveSlicesOfTheSameOrder() throws Exception {
		for (int i = 0; i < 7; i++) {
			customer(rep1Token, "Page Test " + (char) ('a' + i), "DE");
		}
		List<Row> all = fetch("?size=200");
		List<Row> paged = new ArrayList<>();
		for (int page = 0; page < 3; page++) {
			paged.addAll(fetch("?size=3&page=" + page));
		}
		assertThat(paged).isEqualTo(all);
		assertThat(fetch("?size=3&page=3")).isEmpty();
		// A rep only pages through own customers.
		assertThat(api(200, "GET", "/api/customers?size=200", null, rep2Token)).isEmpty();
	}
}
