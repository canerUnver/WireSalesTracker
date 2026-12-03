package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.AbstractIntegrationTest;
import com.wiresales.user.Role;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Login, refresh, logout, lockout, rate limits and password change against real PostgreSQL and Redis. */
class AuthIntegrationTest extends AbstractIntegrationTest {

	private static final String IP = "10.0.0.1";

	private JsonNode loginAs(String email, String password, String ip, int status) throws Exception {
		return expect(status, req("POST", "/api/auth/login", Map.of("email", email, "password", password), null, ip));
	}

	private JsonNode refresh(String token, int status) throws Exception {
		return expect(status, req("POST", "/api/auth/refresh", Map.of("refreshToken", token), null, IP));
	}

	@Test
	void loginNormalizesEmailAndReturnsUserAndTokens() throws Exception {
		createUser("ahmet@example.com", "Ahmet Yilmaz", Role.REP);

		JsonNode res = loginAs(" Ahmet@Example.com ", PASSWORD, IP, 200);

		assertThat(res.get("accessToken").asString()).isNotBlank();
		assertThat(res.get("refreshToken").asString()).hasSizeGreaterThanOrEqualTo(43);
		assertThat(res.get("user").get("email").asString()).isEqualTo("ahmet@example.com");
		assertThat(res.get("user").get("role").asString()).isEqualTo("REP");
		assertThat(res.get("user").has("passwordHash")).isFalse();
		assertThat(users.findByEmail("ahmet@example.com").orElseThrow().getLastLoginAt()).isEqualTo(START);
	}

	@Test
	void loginWorksUnderTurkishDefaultLocale() throws Exception {
		createUser("ibrahim@example.com", "Ibrahim Demir", Role.REP);
		Locale previous = Locale.getDefault();
		Locale.setDefault(Locale.forLanguageTag("tr-TR"));
		try {
			JsonNode res = loginAs("IBRAHIM@example.com", PASSWORD, IP, 200);
			assertThat(res.get("user").get("email").asString()).isEqualTo("ibrahim@example.com");

			createUser("boss@example.com", "The Boss", Role.MANAGER);
			String token = accessToken("boss@example.com", PASSWORD);
			JsonNode err = expect(400, req("POST", "/api/users",
					Map.of("email", "İbrahim@example.com", "fullName", "Other Person", "role", "REP"), token, IP));
			assertThat(err.get("code").asString()).isEqualTo("VALIDATION_ERROR");
		}
		finally {
			Locale.setDefault(previous);
		}
	}

	@Test
	void wrongPasswordAndUnknownEmailGiveTheSameBody() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);

		JsonNode wrong = loginAs("rep@example.com", "not the password", IP, 401);
		JsonNode unknown = loginAs("nobody@example.com", "not the password", IP, 401);

		assertThat(wrong.get("code").asString()).isEqualTo("INVALID_CREDENTIALS");
		assertThat(wrong).isEqualTo(unknown);
	}

	@Test
	void fifthWrongPasswordLocksTheEmailEvenForTheRightPassword() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);
		for (int i = 0; i < 5; i++) {
			loginAs("rep@example.com", "wrong password " + i, IP, 401);
		}

		JsonNode locked = loginAs("rep@example.com", PASSWORD, IP, 429);

		assertThat(locked.get("code").asString()).isEqualTo("TOO_MANY_ATTEMPTS");
		assertThat(locked.get("details").get("retryAfterSeconds").asInt()).isBetween(1, 900);
		assertThat(redis.getExpire("login:lock:email:rep@example.com")).isBetween(1L, 900L);
	}

	@Test
	void managerResetLiftsTheLock() throws Exception {
		createUser("boss@example.com", "The Boss", Role.MANAGER);
		var rep = createUser("rep@example.com", "Rep One", Role.REP);
		String managerToken = accessToken("boss@example.com", PASSWORD);
		for (int i = 0; i < 5; i++) {
			loginAs("rep@example.com", "wrong password " + i, IP, 401);
		}
		loginAs("rep@example.com", PASSWORD, IP, 429);

		JsonNode reset = expect(200, req("POST", "/api/users/" + rep.getId() + "/reset-password", null, managerToken, IP));

		loginAs("rep@example.com", reset.get("temporaryPassword").asString(), IP, 200);
	}

	@Test
	void ipIsBlockedAfter30FailuresEvenWhenForwardedForHeaderChanges() throws Exception {
		for (int i = 0; i < 30; i++) {
			expect(401, req("POST", "/api/auth/login", Map.of("email", "user" + i + "@example.com", "password", "x"),
					null, "10.9.9.9").header("X-Forwarded-For", "1.2.3." + i));
		}

		JsonNode blocked = expect(429, req("POST", "/api/auth/login",
				Map.of("email", "another@example.com", "password", "x"), null, "10.9.9.9")
				.header("X-Forwarded-For", "8.8.8.8"));

		assertThat(blocked.get("code").asString()).isEqualTo("TOO_MANY_ATTEMPTS");
		// A different real address is not affected.
		loginAs("another@example.com", "x", "10.9.9.10", 401);
	}

	@Test
	void refreshEndpointIsLimitedPerIp() throws Exception {
		for (int i = 0; i < 30; i++) {
			refresh("unknown-token-" + i, 401);
		}
		assertThat(refresh("unknown-token-x", 429).get("code").asString()).isEqualTo("TOO_MANY_ATTEMPTS");
	}

	@Test
	void inactiveUserWithRightPasswordGetsAccountDisabled() throws Exception {
		var rep = createUser("rep@example.com", "Rep One", Role.REP);
		rep.changeActive(false, START);
		users.saveAndFlush(rep);

		assertThat(loginAs("rep@example.com", PASSWORD, IP, 401).get("code").asString()).isEqualTo("ACCOUNT_DISABLED");
	}

	@Test
	void temporaryPasswordExpiresAfter72HoursAndResetRestoresIt() throws Exception {
		createUser("boss@example.com", "The Boss", Role.MANAGER);
		String managerToken = accessToken("boss@example.com", PASSWORD);
		JsonNode created = expect(201, req("POST", "/api/users",
				Map.of("email", "new@example.com", "fullName", "New Rep", "role", "REP"), managerToken, IP));
		String temp = created.get("temporaryPassword").asString();
		assertThat(temp).hasSize(12).matches("[A-HJ-NP-Za-km-np-z2-9]{12}");

		clock.advance(Duration.ofHours(73));
		assertThat(loginAs("new@example.com", temp, IP, 401).get("code").asString())
				.isEqualTo("TEMPORARY_PASSWORD_EXPIRED");
		// A wrong password still reports INVALID_CREDENTIALS, not the expiry.
		assertThat(loginAs("new@example.com", "wrong wrong wrong", IP, 401).get("code").asString())
				.isEqualTo("INVALID_CREDENTIALS");

		String managerToken2 = accessToken("boss@example.com", PASSWORD);
		String userId = created.get("user").get("id").asString();
		JsonNode reset = expect(200, req("POST", "/api/users/" + userId + "/reset-password", null, managerToken2, IP));
		loginAs("new@example.com", reset.get("temporaryPassword").asString(), IP, 200);
	}

	@Test
	void mustChangePasswordBlocksEverythingExceptMeAndPassword() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP, "Temp1234abcd", true);
		JsonNode session = loginAs("rep@example.com", "Temp1234abcd", IP, 200);
		String token = session.get("accessToken").asString();
		assertThat(session.get("user").get("mustChangePassword").asBoolean()).isTrue();

		JsonNode blocked = expect(403, req("GET", "/api/test-probe/manager-only", null, token, IP));
		assertThat(blocked.get("code").asString()).isEqualTo("PASSWORD_CHANGE_REQUIRED");
		expect(403, req("GET", "/api/users/options", null, token, IP));
		expect(200, req("GET", "/api/me", null, token, IP));

		JsonNode weak = expect(400, req("POST", "/api/me/password",
				Map.of("currentPassword", "Temp1234abcd", "newPassword", "company123"), token, IP));
		assertThat(weak.get("code").asString()).isEqualTo("WEAK_PASSWORD");
		assertThat(weak.get("details").get("reason").asString()).isEqualTo("TOO_COMMON");
		expect(400, req("POST", "/api/me/password",
				Map.of("currentPassword", "wrong wrong wrong", "newPassword", PASSWORD), token, IP));

		expect(204, req("POST", "/api/me/password",
				Map.of("currentPassword", "Temp1234abcd", "newPassword", PASSWORD, "refreshToken",
						session.get("refreshToken").asString()), token, IP));

		expect(200, req("GET", "/api/users/options", null, token, IP));
		assertThat(users.findByEmail("rep@example.com").orElseThrow().isMustChangePassword()).isFalse();
	}

	@Test
	void refreshRotatesAndOldTokenWorksOnlyInsideTheGraceWindow() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);
		String first = loginAs("rep@example.com", PASSWORD, IP, 200).get("refreshToken").asString();
		String otherDevice = loginAs("rep@example.com", PASSWORD, IP, 200).get("refreshToken").asString();

		JsonNode second = refresh(first, 200);
		String secondToken = second.get("refreshToken").asString();
		assertThat(secondToken).isNotEqualTo(first);

		// 10 seconds later the lost response is retried: new tokens, other sessions stay alive.
		clock.advance(Duration.ofSeconds(10));
		JsonNode third = refresh(first, 200);
		assertThat(third.get("refreshToken").asString()).isNotIn(first, secondToken);
		refresh(otherDevice, 200);

		// 2 minutes after the rotation: reuse is treated as theft.
		clock.advance(Duration.ofMinutes(2));
		assertThat(refresh(first, 401).get("code").asString()).isEqualTo("SESSION_REVOKED");
		// ... it ended every session of the user, including the newest tokens.
		assertThat(refresh(third.get("refreshToken").asString(), 401).get("code").asString()).isEqualTo("SESSION_EXPIRED");
		assertThat(refresh(otherDevice, 401).get("code").asString()).isIn("SESSION_EXPIRED", "SESSION_REVOKED");
	}

	@Test
	void refreshTokenOlderThan30DaysIsExpired() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);
		String token = loginAs("rep@example.com", PASSWORD, IP, 200).get("refreshToken").asString();

		clock.advance(Duration.ofDays(31));

		assertThat(refresh(token, 401).get("code").asString()).isEqualTo("SESSION_EXPIRED");
	}

	@Test
	void logoutRevokesTheSessionAndIsIdempotent() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);
		String token = loginAs("rep@example.com", PASSWORD, IP, 200).get("refreshToken").asString();

		expect(204, req("POST", "/api/auth/logout", Map.of("refreshToken", token), null, IP));
		expect(204, req("POST", "/api/auth/logout", Map.of("refreshToken", token), null, IP));
		expect(204, req("POST", "/api/auth/logout", Map.of("refreshToken", "never-existed"), null, IP));

		assertThat(refresh(token, 401).get("code").asString()).isEqualTo("SESSION_EXPIRED");
	}

	@Test
	void passwordChangeKeepsOnlyTheCurrentSession() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);
		JsonNode a = loginAs("rep@example.com", PASSWORD, IP, 200);
		JsonNode b = loginAs("rep@example.com", PASSWORD, IP, 200);

		expect(204, req("POST", "/api/me/password", Map.of("currentPassword", PASSWORD, "newPassword",
				"a brand new passphrase", "refreshToken", a.get("refreshToken").asString()),
				a.get("accessToken").asString(), IP));

		assertThat(refresh(b.get("refreshToken").asString(), 401).get("code").asString()).isEqualTo("SESSION_EXPIRED");
		refresh(a.get("refreshToken").asString(), 200);
		loginAs("rep@example.com", "a brand new passphrase", IP, 200);
	}

	@Test
	void expiredAccessTokenReturnsTokenExpiredAndGarbageReturnsUnauthenticated() throws Exception {
		createUser("rep@example.com", "Rep One", Role.REP);
		String token = accessToken("rep@example.com", PASSWORD);
		expect(200, req("GET", "/api/me", null, token, IP));

		clock.advance(Duration.ofMinutes(16));

		assertThat(expect(401, req("GET", "/api/me", null, token, IP)).get("code").asString()).isEqualTo("TOKEN_EXPIRED");
		assertThat(expect(401, req("GET", "/api/me", null, "not.a.jwt", IP)).get("code").asString())
				.isEqualTo("UNAUTHENTICATED");
		assertThat(expect(401, req("GET", "/api/me", null, null, IP)).get("code").asString()).isEqualTo("UNAUTHENTICATED");
	}
}
