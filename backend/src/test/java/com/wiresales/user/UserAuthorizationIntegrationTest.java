package com.wiresales.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Manager-only actions, the 401/403/404 rules, deactivation and role changes. */
class UserAuthorizationIntegrationTest extends AbstractIntegrationTest {

	private static final String IP = "10.0.1.1";

	private AppUser manager;
	private AppUser rep1;
	private AppUser rep2;
	private String managerToken;
	private String rep1Token;
	private String rep2Token;

	@BeforeEach
	void users() throws Exception {
		manager = createUser("boss@example.com", "The Boss", Role.MANAGER);
		rep1 = createUser("rep1@example.com", "Can Rep", Role.REP);
		rep2 = createUser("rep2@example.com", "Deniz Rep", Role.REP);
		managerToken = accessToken("boss@example.com", PASSWORD);
		rep1Token = accessToken("rep1@example.com", PASSWORD);
		rep2Token = accessToken("rep2@example.com", PASSWORD);
	}

	private JsonNode code(int status, String method, String path, Object body, String token) throws Exception {
		return expect(status, req(method, path, body, token, IP));
	}

	@Test
	void repGetsForbiddenOnManagerActions() throws Exception {
		for (JsonNode res : List.of(
				code(403, "GET", "/api/users", null, rep1Token),
				code(403, "POST", "/api/users", Map.of("email", "x@y.z", "fullName", "Xy", "role", "REP"), rep1Token),
				code(403, "PATCH", "/api/users/" + rep2.getId(), Map.of("fullName", "Hacked"), rep1Token),
				code(403, "POST", "/api/users/" + rep2.getId() + "/reset-password", null, rep1Token),
				code(403, "GET", "/api/users/" + rep2.getId() + "/open-quote-count", null, rep1Token),
				code(403, "PUT", "/api/settings/auth.accessTokenMinutes", Map.of("value", "30"), rep1Token),
				code(403, "GET", "/api/test-probe/manager-only", null, rep1Token))) {
			assertThat(res.get("code").asString()).isEqualTo("FORBIDDEN");
		}
		code(200, "GET", "/api/settings", null, rep1Token);
		code(200, "PUT", "/api/settings/auth.accessTokenMinutes", Map.of("value", "30"), managerToken);
		code(400, "PUT", "/api/settings/auth.accessTokenMinutes", Map.of("value", "3"), managerToken);
		code(200, "GET", "/api/test-probe/manager-only", null, managerToken);
	}

	@Test
	void repCannotSeeAnotherRepsRecordAndTheBodyEqualsAMissingRecord() throws Exception {
		JsonNode created = code(200, "POST", "/api/test-probe/records",
				Map.of("ownerId", rep2.getId().toString()), rep1Token);
		String id = created.get("id").asString();
		// ownerId sent by the client is ignored.
		assertThat(created.get("ownerId").asString()).isEqualTo(rep1.getId().toString());

		JsonNode other = code(404, "GET", "/api/test-probe/records/" + id, null, rep2Token);
		JsonNode missing = code(404, "GET", "/api/test-probe/records/" + UUID.randomUUID(), null, rep2Token);
		assertThat(other.get("code").asString()).isEqualTo("NOT_FOUND");
		assertThat(other).isEqualTo(missing);

		code(200, "GET", "/api/test-probe/records/" + id, null, rep1Token);
		code(200, "GET", "/api/test-probe/records/" + id, null, managerToken);

		// Changing the owner is a manager-only action (403 for reps, even on their own record).
		code(403, "PUT", "/api/test-probe/records/" + id + "/owner", Map.of("ownerId", rep2.getId().toString()), rep1Token);
		code(200, "PUT", "/api/test-probe/records/" + id + "/owner", Map.of("ownerId", rep2.getId().toString()), managerToken);
		code(200, "GET", "/api/test-probe/records/" + id, null, rep2Token);
		code(404, "GET", "/api/test-probe/records/" + id, null, rep1Token);
	}

	@Test
	void unknownUrlIsAuthenticatedFirstThenNotFound() throws Exception {
		assertThat(code(401, "GET", "/api/does-not-exist", null, null).get("code").asString()).isEqualTo("UNAUTHENTICATED");
		assertThat(code(404, "GET", "/api/does-not-exist", null, rep1Token).get("code").asString()).isEqualTo("NOT_FOUND");
	}

	@Test
	void systemActorHasNoUserId() throws Exception {
		JsonNode res = code(200, "GET", "/api/test-probe/job-actor", null, rep1Token);
		assertThat(res.get("isSystem").asBoolean()).isTrue();
		assertThat(res.get("actorIsNull").asBoolean()).isTrue();
	}

	@Test
	void createUserChecksEmailAndNeverReturnsHashes() throws Exception {
		JsonNode created = code(201, "POST", "/api/users",
				Map.of("email", "New.Rep@Example.com", "fullName", "  New Rep ", "role", "REP"), managerToken);
		assertThat(created.get("user").get("email").asString()).isEqualTo("new.rep@example.com");
		assertThat(created.get("user").get("fullName").asString()).isEqualTo("New Rep");
		assertThat(created.get("user").get("mustChangePassword").asBoolean()).isTrue();
		assertThat(created.get("temporaryPassword").asString()).hasSize(12);

		assertThat(code(409, "POST", "/api/users",
				Map.of("email", "NEW.REP@example.com", "fullName", "Dup", "role", "REP"), managerToken)
				.get("code").asString()).isEqualTo("EMAIL_TAKEN");
		assertThat(code(400, "POST", "/api/users",
				Map.of("email", "no-at-sign", "fullName", "Bad Mail", "role", "REP"), managerToken)
				.get("code").asString()).isEqualTo("VALIDATION_ERROR");

		String list = run(req("GET", "/api/users", null, managerToken, IP)).getResponse().getContentAsString();
		assertThat(list).doesNotContain("passwordHash", "password_hash", "temporaryPassword", "$2a$");
		assertThat(code(200, "GET", "/api/users?role=MANAGER", null, managerToken)).hasSize(1);
	}

	@Test
	void optionsAreActiveOnlyByDefaultAndInTurkishOrder() throws Exception {
		createUser("caglar@example.com", "Çağlar Aksoy", Role.REP);
		AppUser gone = createUser("gone@example.com", "Eski Kullanici", Role.REP);
		gone.changeActive(false, START);
		users.saveAndFlush(gone);

		JsonNode active = code(200, "GET", "/api/users/options", null, rep1Token);
		JsonNode all = code(200, "GET", "/api/users/options?includeInactive=true", null, rep1Token);

		List<String> names = active.valueStream().map(n -> n.get("fullName").asString()).toList();
		// "Can Rep" < "Çağlar Aksoy" < "Deniz Rep", then the rest.
		assertThat(names.subList(0, 3)).containsExactly("Can Rep", "Çağlar Aksoy", "Deniz Rep");
		assertThat(names).doesNotContain("Eski Kullanici");
		assertThat(all.valueStream().filter(n -> n.get("fullName").asString().equals("Eski Kullanici")).findFirst()
				.orElseThrow().get("active").asBoolean()).isFalse();
	}

	@Test
	void deactivatedUserIsRejectedOnTheNextRequestWithAnUnexpiredToken() throws Exception {
		code(200, "GET", "/api/me", null, rep1Token); // fills the 60 s cache

		JsonNode res = code(200, "PATCH", "/api/users/" + rep1.getId(), Map.of("active", false), managerToken);
		assertThat(res.get("reassignedQuoteCount").asInt()).isZero();
		assertThat(redis.hasKey("user:" + rep1.getId())).isFalse(); // evicted by the update

		assertThat(code(401, "GET", "/api/me", null, rep1Token).get("code").asString()).isEqualTo("ACCOUNT_DISABLED");
		// Their refresh tokens are revoked too.
		assertThat(jdbc.queryForObject("select count(*) from refresh_token where user_id = ? and revoked_at is null",
				Integer.class, rep1.getId())).isZero();

		code(200, "PATCH", "/api/users/" + rep1.getId(), Map.of("active", true), managerToken);
		code(200, "GET", "/api/me", null, rep1Token);
	}

	@Test
	void reassignTargetMustBeAnotherActiveUser() throws Exception {
		AppUser inactive = createUser("off@example.com", "Off Rep", Role.REP);
		inactive.changeActive(false, START);
		users.saveAndFlush(inactive);

		for (UUID target : List.of(inactive.getId(), rep1.getId(), UUID.randomUUID())) {
			JsonNode err = code(400, "PATCH", "/api/users/" + rep1.getId(),
					Map.of("active", false, "reassignOpenQuotesTo", target.toString()), managerToken);
			assertThat(err.get("code").asString()).isEqualTo("INVALID_REASSIGN_TARGET");
		}
		assertThat(users.findById(rep1.getId()).orElseThrow().isActive()).isTrue();

		JsonNode ok = code(200, "PATCH", "/api/users/" + rep1.getId(),
				Map.of("active", false, "reassignOpenQuotesTo", rep2.getId().toString()), managerToken);
		assertThat(ok.get("reassignedQuoteCount").asInt()).isZero(); // no-op until the quote tracker exists
		assertThat(code(200, "GET", "/api/users/" + rep1.getId() + "/open-quote-count", null, managerToken)
				.get("count").asInt()).isZero();
	}

	@Test
	void roleChangeTakesEffectOnTheNextRequest() throws Exception {
		code(403, "GET", "/api/users", null, rep1Token);

		code(200, "PATCH", "/api/users/" + rep1.getId(), Map.of("role", "MANAGER"), managerToken);

		code(200, "GET", "/api/users", null, rep1Token);
	}

	@Test
	void managerCannotDeactivateOrDemoteSelf() throws Exception {
		for (Map<String, Object> change : List.<Map<String, Object>>of(Map.of("active", false), Map.of("role", "REP"))) {
			JsonNode err = code(409, "PATCH", "/api/users/" + manager.getId(), change, managerToken);
			assertThat(err.get("code").asString()).isEqualTo("CANNOT_CHANGE_SELF");
		}
		assertThat(code(409, "POST", "/api/users/" + manager.getId() + "/reset-password", null, managerToken)
				.get("code").asString()).isEqualTo("CANNOT_CHANGE_SELF");
		// Renaming oneself is fine.
		code(200, "PATCH", "/api/users/" + manager.getId(), Map.of("fullName", "The Big Boss"), managerToken);
	}

	@Test
	void changingAnotherUsersEmailChecksUniqueness() throws Exception {
		assertThat(code(409, "PATCH", "/api/users/" + rep1.getId(), Map.of("email", "REP2@example.com"), managerToken)
				.get("code").asString()).isEqualTo("EMAIL_TAKEN");
		code(404, "PATCH", "/api/users/" + UUID.randomUUID(), Map.of("fullName", "Nobody"), managerToken);
	}
}
