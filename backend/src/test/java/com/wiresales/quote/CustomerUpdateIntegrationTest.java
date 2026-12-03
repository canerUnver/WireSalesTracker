package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.user.Role;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** PATCH /api/customers/{id}: rename, country change, optimistic locking. */
class CustomerUpdateIntegrationTest extends AbstractQuoteIntegrationTest {

	private JsonNode patch(int status, String id, Map<String, Object> body, String token) throws Exception {
		return api(status, "PATCH", "/api/customers/" + id, body, token);
	}

	@Test
	void renameWorksForTheOwnerAndTheManager() throws Exception {
		String id = customer(rep1Token, "Acme GmbH", "DE");
		JsonNode r = patch(200, id, Map.of("name", "Acme Steel GmbH", "contactName", "Hans", "ownerId",
				rep2.getId().toString(), "normalizedName", "hacked"), managerToken);
		assertThat(r.get("name").asString()).isEqualTo("Acme Steel GmbH");
		assertThat(r.get("contactName").asString()).isEqualTo("Hans");
		assertThat(r.get("ownerId").asString()).isEqualTo(rep1.getId().toString());
		assertThat(r.get("updatedBy").asString()).isEqualTo(manager.getId().toString());
		assertThat(r.get("version").asInt()).isEqualTo(1);
		assertThat(jdbc.queryForObject("select normalized_name from customer", String.class)).isEqualTo("acme steel");
		// Blank clears.
		assertThat(patch(200, id, Map.of("contactName", " "), rep1Token).get("contactName").isNull()).isTrue();
		// Searchable under the new name.
		assertThat(api(200, "GET", "/api/customers?q=steel", null, rep1Token)).hasSize(1);
	}

	@Test
	void renameToAnExistingCustomerInTheSameCountryIsRejected() throws Exception {
		String beta = customer(rep1Token, "Beta", "DE");
		String acme = customer(rep1Token, "Acme", "DE");
		JsonNode dup = patch(409, acme, Map.of("name", "BETA Ltd."), rep1Token);
		assertThat(dup.get("code").asString()).isEqualTo("DUPLICATE_CUSTOMER");
		assertThat(dup.get("details").get("existingCustomerId").asString()).isEqualTo(beta);
	}

	@Test
	void theSameNameInAnotherCountryIsAllowed() throws Exception {
		customer(rep1Token, "Beta", "FR");
		String acme = customer(rep1Token, "Acme", "DE");
		assertThat(patch(200, acme, Map.of("name", "Beta"), rep1Token).get("name").asString()).isEqualTo("Beta");
		// Moving into a country that already has the name is a duplicate.
		assertThat(patch(409, acme, Map.of("countryCode", "fr"), rep1Token).get("code").asString())
				.isEqualTo("DUPLICATE_CUSTOMER");
	}

	@Test
	void caseOnlyRenameIsAllowed() throws Exception {
		String id = customer(rep1Token, "Acme GmbH", "DE");
		assertThat(patch(200, id, Map.of("name", "ACME"), rep1Token).get("name").asString()).isEqualTo("ACME");
	}

	@Test
	void countryChangeIsBlockedByAnOpenTryQuoteButNotByClosedOnes() throws Exception {
		String id = customer(rep1Token, "Demir A.S.", "TR");
		JsonNode quote = createDraft(rep1Token, draftWith(id, "currency", "TRY", line("TON", "10", "900", null)));
		String quoteNo = quote.get("quoteNo").asString();

		JsonNode blocked = patch(409, id, Map.of("countryCode", "DE"), managerToken);
		assertThat(blocked.get("code").asString()).isEqualTo("CUSTOMER_HAS_OPEN_TRY_QUOTES");
		assertThat(blocked.get("details").get("quoteNumbers").get(0).asString()).isEqualTo(quoteNo);
		assertThat(jdbc.queryForObject("select country_code from customer", String.class)).isEqualTo("TR");

		// A closed TRY quote does not block.
		jdbc.update("update quote set status = 'LOST'");
		assertThat(patch(200, id, Map.of("countryCode", "DE"), managerToken).get("countryCode").asString()).isEqualTo("DE");
	}

	@Test
	void staleVersionIsAConflict() throws Exception {
		String id = customer(rep1Token, "Acme", "DE");
		patch(200, id, Map.of("name", "Acme 2", "version", 0), rep1Token);
		JsonNode stale = patch(409, id, Map.of("name", "Acme 3", "version", 0), managerToken);
		assertThat(stale.get("code").asString()).isEqualTo("CONFLICT");
		assertThat(patch(200, id, Map.of("name", "Acme 3", "version", 1), managerToken).get("version").asInt()).isEqualTo(2);
	}

	@Test
	void validationUnknownIdLoginAndPasswordGate() throws Exception {
		String id = customer(rep1Token, "Acme", "DE");
		assertThat(patch(400, id, Map.of("countryCode", "XX"), rep1Token).get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(patch(400, id, Map.of("name", "  "), rep1Token).get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(patch(400, id, Map.of("contactEmail", "nope"), rep1Token).get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(patch(404, UUID.randomUUID().toString(), Map.of("name", "X"), rep1Token).get("code").asString())
				.isEqualTo("NOT_FOUND");
		api(401, "PATCH", "/api/customers/" + id, Map.of("name", "X"), null);

		createUser("temp@example.com", "Temp Rep", Role.REP, PASSWORD, true);
		String tempToken = accessToken("temp@example.com", PASSWORD);
		assertThat(patch(403, id, Map.of("name", "X"), tempToken).get("code").asString()).isEqualTo("PASSWORD_CHANGE_REQUIRED");
	}
}
