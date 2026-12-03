package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Customer search, quick-create and the duplicate check. */
class CustomerIntegrationTest extends AbstractQuoteIntegrationTest {

	@Test
	void quickCreateThenSearchFindsTheCustomerForTheOwnerAndTheManager() throws Exception {
		String id = customer(rep1Token, "Acme GmbH", "DE");

		JsonNode hits = api(200, "GET", "/api/customers?q=acm", null, managerToken);
		assertThat(hits).hasSize(1);
		assertThat(hits.get(0).get("id").asString()).isEqualTo(id);
		assertThat(hits.get(0).get("ownerId").asString()).isEqualTo(rep1.getId().toString());
		// "Acme GmbH" as a query finds "acme" because the legal suffix is stripped from the query too.
		assertThat(api(200, "GET", "/api/customers?q=Acme GmbH", null, managerToken)).hasSize(1);
		assertThat(api(200, "GET", "/api/customers?q=zzz", null, managerToken)).isEmpty();
	}

	@Test
	void searchMatchesTurkishLettersAndAShortTextOnlyBrowses() throws Exception {
		customer(rep1Token, "Çelik Demir A.Ş.", "TR");
		// One character (or none) browses instead of failing; one character still filters.
		assertThat(api(200, "GET", "/api/customers?q=a", null, rep1Token)).hasSize(0);
		assertThat(api(200, "GET", "/api/customers?q=c", null, rep1Token)).hasSize(1);
		assertThat(api(200, "GET", "/api/customers", null, rep1Token)).hasSize(1);
		assertThat(api(200, "GET", "/api/customers?q=celik", null, rep1Token)).hasSize(1);
		assertThat(api(200, "GET", "/api/customers?q=ÇELIK", null, rep1Token)).hasSize(1);
		// LIKE wildcards are literal text.
		assertThat(api(200, "GET", "/api/customers?q=__", null, rep1Token)).isEmpty();
	}

	@Test
	void searchIsPagedLikeBrowseWithoutAnArtificialCap() throws Exception {
		for (int i = 0; i < 25; i++) {
			customer(rep1Token, "Steel Trader " + (char) ('a' + i), "DE");
		}
		assertThat(api(200, "GET", "/api/customers?q=steel", null, rep1Token)).hasSize(25);
		assertThat(api(200, "GET", "/api/customers?q=steel&size=20", null, rep1Token)).hasSize(20);
		assertThat(api(200, "GET", "/api/customers?q=steel&size=20&page=1", null, rep1Token)).hasSize(5);
	}

	@Test
	void duplicateUnderTheSameRepOrForAManagerReturnsTheExistingId() throws Exception {
		String acme = customer(rep1Token, "ACME", "DE");
		JsonNode dup = api(409, "POST", "/api/customers", Map.of("name", "Acme GmbH", "countryCode", "DE"), rep1Token);
		assertThat(dup.get("code").asString()).isEqualTo("DUPLICATE_CUSTOMER");
		assertThat(dup.get("details").get("existingCustomerId").asString()).isEqualTo(acme);

		String demir = customer(rep1Token, "Demir A.Ş.", "TR");
		JsonNode dupTr = api(409, "POST", "/api/customers", Map.of("name", "demir as", "countryCode", "TR"), managerToken);
		assertThat(dupTr.get("details").get("existingCustomerId").asString()).isEqualTo(demir);
	}

	@Test
	void theSameNameInAnotherCountryIsAccepted() throws Exception {
		customer(rep1Token, "ACME", "DE");
		customer(rep1Token, "Acme", "FR");
		assertThat(jdbc.queryForObject("select count(*) from customer", Integer.class)).isEqualTo(2);
	}

	@Test
	void quickCreateValidatesNameAndCountry() throws Exception {
		for (Map<String, String> bad : java.util.List.of(
				Map.of("name", "Acme", "countryCode", "XX"),
				Map.of("name", "Acme", "countryCode", "D"),
				Map.of("name", "   ", "countryCode", "DE"),
				Map.of("name", " . , ", "countryCode", "DE"))) {
			assertThat(api(400, "POST", "/api/customers", bad, rep1Token).get("code").asString()).isEqualTo("VALIDATION_ERROR");
		}
		// The country code is normalized to upper case; an ownerId from the client is ignored.
		JsonNode ok = api(201, "POST", "/api/customers",
				Map.of("name", "Lower Co", "countryCode", "de", "ownerId", rep2.getId().toString()), rep1Token);
		assertThat(ok.get("countryCode").asString()).isEqualTo("DE");
		assertThat(ok.get("ownerId").asString()).isEqualTo(rep1.getId().toString());
	}

	@Test
	void customersNeedALogin() throws Exception {
		api(401, "GET", "/api/customers?q=ab", null, null);
	}
}
