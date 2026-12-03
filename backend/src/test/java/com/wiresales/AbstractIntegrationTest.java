package com.wiresales;

import com.wiresales.auth.PasswordService;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import com.wiresales.user.UserRepository;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Shared setup: real PostgreSQL and Redis (Testcontainers), a movable clock, MockMvc. All subclasses share one Spring
 * context, so the containers start once.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, TestClockConfig.class })
public abstract class AbstractIntegrationTest {

	protected static final Instant START = Instant.parse("2026-11-09T09:00:00Z");
	protected static final String PASSWORD = "copper wire roll 2026";

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		// Random per run; never a real secret.
		registry.add("app.jwt.secret", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
		registry.add("app.bootstrap.email", () -> "");
		// Test-only speed-up: production keeps cost 12.
		registry.add("app.security.bcrypt-strength", () -> "4");
		// Short enough to test the Redis circuit breaker quickly; production keeps 30 s.
		registry.add("app.redis.breaker-open-seconds", () -> "2");
	}

	@Autowired
	protected MockMvc mvc;
	@Autowired
	protected JsonMapper json;
	@Autowired
	protected JdbcTemplate jdbc;
	@Autowired
	protected StringRedisTemplate redis;
	@Autowired
	protected MutableClock clock;
	@Autowired
	protected UserRepository users;
	@Autowired
	protected PasswordService passwords;

	@BeforeEach
	void resetState() {
		jdbc.update("delete from sales_target");
		jdbc.update("delete from lead");
		jdbc.update("delete from price_approval_line");
		jdbc.update("delete from price_approval");
		jdbc.update("delete from price_base");
		jdbc.update("delete from price_extra");
		jdbc.update("update setting set value = '3' where key = 'pricing.repMaxDiscountPct'");
		jdbc.update("update setting set value = '8' where key = 'pricing.spreadFlagPct'");
		jdbc.update("delete from quote_activity_line_price");
		jdbc.update("delete from quote_activity");
		jdbc.update("delete from quote_line");
		jdbc.update("delete from quote");
		jdbc.update("delete from customer");
		jdbc.update("delete from trade_measure");
		jdbc.update("delete from country_rule");
		jdbc.update("delete from quote_number_counter");
		jdbc.update("update setting set value = '7' where key = 'quote.defaultValidityDays'");
		jdbc.update("update setting set value = '3' where key = 'quote.followUpBusinessDays'");
		jdbc.update("update setting set value = '7' where key = 'quote.maxBackdateDays'");
		jdbc.update("update setting set value = '60' where key = 'order.autoCloseDays'");
		jdbc.update("update setting set value = '2000-01-01' where key = 'order.autoCloseStartDate'");
		jdbc.update("update setting set value = '25' where key = 'quote.tonsPerContainer'");
		jdbc.update("update setting set value = '14' where key = 'order.confirmationAlertDays'");
		jdbc.update("update setting set value = '90' where key = 'reorder.dormantDays'");
		jdbc.update("update setting set value = 'Fabrika' where key = 'quote.defaultPlace.EXW'");
		jdbc.update("update setting set value = 'İzmir' where key = 'quote.defaultPlace.FOB'");
		jdbc.update("delete from refresh_token");
		jdbc.update("delete from app_user");
		jdbc.update("update setting set value = '15' where key in ('auth.loginLockMinutes', 'auth.accessTokenMinutes')");
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
		clock.set(START);
	}

	/** Creates an active user with a chosen password and no forced change. */
	protected AppUser createUser(String email, String fullName, Role role) {
		return createUser(email, fullName, role, PASSWORD, false);
	}

	protected AppUser createUser(String email, String fullName, Role role, String password, boolean mustChange) {
		AppUser user = new AppUser(email, fullName, role, passwords.hash(password), null, clock.instant());
		if (mustChange) {
			user.setTemporaryPassword(user.getPasswordHash(), clock.instant().plusSeconds(72 * 3600), clock.instant());
		}
		else {
			user.setSeedPassword(user.getPasswordHash(), clock.instant());
		}
		return users.saveAndFlush(user);
	}

	/** A JSON request. {@code token} (access token) and {@code ip} (remote address) may be null. */
	protected MockHttpServletRequestBuilder req(String method, String path, Object body, String token, String ip) {
		MockHttpServletRequestBuilder b = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), path)
				.contentType(MediaType.APPLICATION_JSON);
		if (body != null) {
			b.content(json.writeValueAsString(body));
		}
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		if (ip != null) {
			b.with(r -> {
				r.setRemoteAddr(ip);
				return r;
			});
		}
		return b;
	}

	protected MvcResult run(MockHttpServletRequestBuilder builder) throws Exception {
		return mvc.perform(builder).andReturn();
	}

	protected JsonNode body(MvcResult result) {
		String content = new String(result.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
		return content.isEmpty() ? json.createObjectNode() : json.readTree(content);
	}

	/** Runs the request, asserts the status and returns the parsed JSON body (empty object if none). */
	protected JsonNode expect(int status, MockHttpServletRequestBuilder builder) throws Exception {
		MvcResult result = run(builder);
		org.assertj.core.api.Assertions.assertThat(result.getResponse().getStatus())
				.as(result.getResponse().getContentAsString()).isEqualTo(status);
		return body(result);
	}

	protected JsonNode login(String email, String password) throws Exception {
		return expect(200, req("POST", "/api/auth/login", java.util.Map.of("email", email, "password", password), null, null));
	}

	protected String accessToken(String email, String password) throws Exception {
		return login(email, password).get("accessToken").asString();
	}
}
