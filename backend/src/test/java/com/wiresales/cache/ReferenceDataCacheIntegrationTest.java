package com.wiresales.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.auth.CurrentUser;
import com.wiresales.pricing.PriceListService;
import com.wiresales.quote.AbstractQuoteIntegrationTest;
import com.wiresales.quote.QuoteEnums.Coating;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.setting.SettingService;
import com.wiresales.trade.TradeService;
import com.wiresales.user.Role;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;

/**
 * Redis reference-data caches: hits avoid PostgreSQL, writes evict, rollbacks leave the cache alone, a Redis outage
 * never breaks a request and the circuit breaker skips Redis. A hit is proven by changing the row behind the
 * application's back with plain SQL: a cache hit still returns the old value.
 */
class ReferenceDataCacheIntegrationTest extends AbstractQuoteIntegrationTest {

	private static final String SETTINGS_KEY = "sales:v1:settings::all";
	private static final String VALIDITY = "quote.defaultValidityDays";

	@Autowired
	SettingService settings;
	@Autowired
	PriceListService priceList;
	@Autowired
	TradeService trade;
	@Autowired
	TransactionTemplate tx;
	@Autowired
	RedisCircuitBreaker breaker;
	@Autowired
	@Qualifier("redisContainer")
	GenericContainer<?> redisContainer;

	// ------------------------------------------------------------------------------------------ settings

	@Test
	void settingsComeFromRedisUntilAnUpdateEvictsThem() throws Exception {
		assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(7);
		assertThat(redis.hasKey(SETTINGS_KEY)).isTrue();
		assertThat(redis.getExpire(SETTINGS_KEY)).isBetween(1L, 600L); // 10 minutes at most

		jdbc.update("update setting set value = '9' where key = ?", VALIDITY);
		assertThat(settings.getInt(VALIDITY, 0)).as("cache hit: PostgreSQL is not read").isEqualTo(7);

		api(200, "PUT", "/api/settings/" + VALIDITY, Map.of("value", "5"), managerToken);
		assertThat(redis.hasKey(SETTINGS_KEY)).as("evicted after commit").isFalse();
		assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(5);
	}

	@Test
	void aRolledBackSettingUpdateNeitherEvictsNorPoisonsTheCache() {
		assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(7);
		asManager();
		try {
			tx.executeWithoutResult(status -> {
				settings.update(VALIDITY, "12");
				status.setRollbackOnly();
			});
		}
		finally {
			SecurityContextHolder.clearContext();
		}
		assertThat(redis.hasKey(SETTINGS_KEY)).as("not evicted").isTrue();
		assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(7);
		jdbc.update("update setting set value = '9' where key = ?", VALIDITY);
		assertThat(settings.getInt(VALIDITY, 0)).as("still the cached, committed value").isEqualTo(7);
	}

	// ------------------------------------------------------------------------------------- price list

	@Test
	void thePriceListIsOneCachedSnapshotEvictedByEveryPriceWrite() throws Exception {
		JsonNode base = api(201, "POST", "/api/pricing/base",
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1000"), managerToken);
		api(201, "POST", "/api/pricing/extras", Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "type",
				"ZINC_CLASS", "zincGsmMin", 60, "zincGsmMax", 100, "amountPerTon", "50"), managerToken);

		assertThat(listPrice(60)).isEqualByComparingTo("1050");
		assertThat(redis.hasKey("sales:v1:priceList::all")).isTrue();
		assertThat(listPrice(30)).as("extra does not match").isEqualByComparingTo("1000");

		jdbc.update("update price_base set base_price_per_ton = 2000");
		assertThat(listPrice(60)).as("cache hit").isEqualByComparingTo("1050");

		api(200, "PUT", "/api/pricing/base/" + base.get("id").asString(),
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1100"), managerToken);
		assertThat(listPrice(60)).isEqualByComparingTo("1150");

		api(404, "DELETE", "/api/pricing/base/" + java.util.UUID.randomUUID(), null, managerToken);
		assertThat(redis.hasKey("sales:v1:priceList::all")).as("a failed write does not evict").isTrue();
		api(204, "DELETE", "/api/pricing/base/" + base.get("id").asString(), null, managerToken);
		assertThat(priceList.listPrice(ProductCategory.GALVANIZED_WIRE, Currency.USD, TODAY, null, Coating.NONE, 60,
				BigDecimal.ONE)).isEmpty();
	}

	private BigDecimal listPrice(int zinc) {
		return priceList.listPrice(ProductCategory.GALVANIZED_WIRE, Currency.USD, TODAY, null, Coating.NONE, zinc,
				BigDecimal.ONE).orElseThrow().listPricePerTon();
	}

	// ------------------------------------------------------------------------------------------- trade

	@Test
	void countryRulesAndTradeMeasuresAreCachedAndEvicted() throws Exception {
		api(200, "PUT", "/api/country-rules/DE", Map.of("requiredDocuments", List.of("EUR.1"), "notes", "first"),
				managerToken);
		assertThat(trade.ruleFor("DE").orElseThrow().notes()).isEqualTo("first");
		jdbc.update("update country_rule set notes = 'sql'");
		assertThat(trade.ruleFor("DE").orElseThrow().notes()).as("cache hit").isEqualTo("first");
		api(200, "PUT", "/api/country-rules/DE", Map.of("requiredDocuments", List.of("EUR.1"), "notes", "second"),
				managerToken);
		assertThat(trade.ruleFor("DE").orElseThrow().notes()).isEqualTo("second");
		assertThat(trade.ruleFor("FR")).isEmpty();

		Map<String, Object> measure = Map.of("name", "Anti-dumping A", "type", "ANTI_DUMPING", "scopeCountries",
				List.of("EU"), "status", "DEFINITIVE");
		String id = api(201, "POST", "/api/trade-measures", measure, managerToken).get("id").asString();
		assertThat(trade.matching("DE", List.of(ProductCategory.GALVANIZED_WIRE))).hasSize(1);
		jdbc.update("update trade_measure set active = false");
		assertThat(trade.matching("DE", List.of(ProductCategory.GALVANIZED_WIRE))).as("cache hit").hasSize(1);
		api(200, "PUT", "/api/trade-measures/" + id, Map.of("name", "Anti-dumping A", "type", "ANTI_DUMPING",
				"scopeCountries", List.of("EU"), "status", "DEFINITIVE", "active", false), managerToken);
		assertThat(trade.matching("DE", List.of(ProductCategory.GALVANIZED_WIRE))).isEmpty();
	}

	// ------------------------------------------------------------------------------ counters and TTLs

	@Test
	void everyRedisCounterAndUserEntryCarriesATtl() throws Exception {
		for (int i = 0; i < 2; i++) {
			expect(401, req("POST", "/api/auth/login", Map.of("email", "rep1@example.com", "password", "wrong"), null,
					"10.9.9.9"));
		}
		assertThat(redis.getExpire("login:fail:email:rep1@example.com")).isBetween(1L, 900L);
		assertThat(redis.getExpire("login:fail:ip:10.9.9.9")).isBetween(1L, 900L);

		// A counter that lost its TTL (the old INCR + EXPIRE crash window) is repaired by the next failure.
		redis.opsForValue().set("login:fail:email:rep1@example.com", "1");
		assertThat(redis.getExpire("login:fail:email:rep1@example.com")).isEqualTo(-1L);
		expect(401, req("POST", "/api/auth/login", Map.of("email", "rep1@example.com", "password", "wrong"), null,
				"10.9.9.9"));
		assertThat(redis.getExpire("login:fail:email:rep1@example.com")).isBetween(1L, 900L);

		expect(200, req("GET", "/api/pricing/base", null, rep1Token, "10.9.9.9")); // loads the current user into Redis
		assertThat(redis.getExpire("user:" + rep1.getId())).isBetween(1L, 60L);

		expect(401, req("POST", "/api/auth/refresh", Map.of("refreshToken", "nope"), null, "10.8.8.8"));
		assertThat(redis.getExpire("refresh:rate:ip:10.8.8.8")).isBetween(1L, 60L);
	}

	// ------------------------------------------------------------------------------------- Redis down

	@Test
	void aRedisOutageNeverBreaksRequestsAndTheBreakerSkipsRedis() throws Exception {
		assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(7);
		var docker = redisContainer.getDockerClient();
		docker.pauseContainerCmd(redisContainer.getContainerId()).exec();
		try {
			// The first call pays the 500 ms timeout and opens the breaker; the request itself still succeeds.
			assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(7);
			assertThat(breaker.isOpen()).isTrue();

			// An update during the outage cannot evict: it must not come back stale afterwards.
			api(200, "PUT", "/api/settings/" + VALIDITY, Map.of("value", "5"), managerToken);

			long start = System.nanoTime();
			assertThat(settings.getInt(VALIDITY, 0)).isEqualTo(5); // straight from PostgreSQL
			expect(401, req("POST", "/api/auth/login", Map.of("email", "rep1@example.com", "password", "wrong"), null,
					"10.7.7.7"));
			expect(200, req("GET", "/api/pricing/base", null, rep1Token, "10.7.7.7"));
			long millis = (System.nanoTime() - start) / 1_000_000;
			assertThat(millis).as("Redis is skipped, not timed out (500 ms each)").isLessThan(450);
		}
		finally {
			docker.unpauseContainerCmd(redisContainer.getContainerId()).exec();
		}
		Thread.sleep(2_200); // app.redis.breaker-open-seconds=2 in tests
		assertThat(breaker.isOpen()).isFalse();
		assertThat(settings.getInt(VALIDITY, 0)).as("the entry cached before the outage was cleared").isEqualTo(5);
		assertThat(redis.hasKey(SETTINGS_KEY)).isTrue();
	}

	private void asManager() {
		CurrentUser user = new CurrentUser(manager.getId(), manager.getFullName(), Role.MANAGER, true, false);
		SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
	}
}
