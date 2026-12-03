package com.wiresales.cache;

import com.wiresales.pricing.PriceListCache.PriceSnapshot;
import com.wiresales.trade.TradeDtos.CountryRuleResponse;
import com.wiresales.trade.TradeDtos.TradeMeasureResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis-backed Spring Cache for reference data only (settings, price list, country rules, trade measures); business
 * data (quotes, customers, reports) is never cached.
 * <ul>
 * <li>Values are JSON (typed per cache, immutable records), never JDK serialization and never JPA entities.</li>
 * <li>Each cache holds one entry (the whole small table) under the key {@code all}, so one eviction is exact.</li>
 * <li>Keys are {@code <prefix><cache>::all}; the prefix carries a schema version
 * ({@code spring.cache.redis.key-prefix}, default {@code sales:v1:}). Bump it when a cached type changes shape.</li>
 * <li>Writes evict through {@code @CacheEvict}; the {@link TransactionAwareCacheManagerProxy} postpones evictions
 * (and puts) to after the surrounding transaction commits, so a rolled-back write never touches the cache and an
 * uncommitted value is never cached.</li>
 * <li>Redis problems fail open: {@link BreakerCache} + {@link FailOpenCacheErrorHandler}.</li>
 * </ul>
 * Known limits (bounded by the TTL): a reader that loaded the old rows just before a commit may re-cache them after the
 * eviction, and rows changed directly in SQL (outside the application) are only picked up when the entry expires.
 */
@Configuration(proxyBeanMethods = false)
@EnableCaching
public class CacheConfig {

	@Bean
	CacheManager cacheManager(RedisConnectionFactory connectionFactory, RedisCircuitBreaker breaker,
			@Value("${spring.cache.redis.key-prefix:sales:v1:}") String prefix,
			@Value("${app.cache.settings-ttl:10m}") Duration settingsTtl,
			@Value("${app.cache.reference-ttl:30m}") Duration referenceTtl) {
		JsonMapper mapper = JsonMapper.builder().build();
		var types = mapper.getTypeFactory();
		Map<String, RedisCacheConfiguration> configs = new LinkedHashMap<>();
		configs.put(CacheNames.SETTINGS, config(prefix, settingsTtl,
				types.constructMapType(Map.class, String.class, String.class), mapper));
		configs.put(CacheNames.PRICE_LIST, config(prefix, referenceTtl, types.constructType(PriceSnapshot.class), mapper));
		configs.put(CacheNames.COUNTRY_RULES, config(prefix, referenceTtl,
				types.constructCollectionType(List.class, CountryRuleResponse.class), mapper));
		configs.put(CacheNames.TRADE_MEASURES, config(prefix, referenceTtl,
				types.constructCollectionType(List.class, TradeMeasureResponse.class), mapper));

		// Immediate (synchronous) writes: with the default fire-and-forget writes a failed eviction would go unnoticed.
		RedisCacheWriter writer = RedisCacheWriter.create(connectionFactory,
				c -> c.batchStrategy(BatchStrategies.scan(100)).immediateWrites());
		RedisCacheManager redis = new RedisCacheManager(writer, RedisCacheConfiguration.defaultCacheConfig(), false, configs);
		redis.afterPropertiesSet();
		return new TransactionAwareCacheManagerProxy(new BreakerCache.Manager(redis, breaker));
	}

	private static RedisCacheConfiguration config(String prefix, Duration ttl, JavaType type, JsonMapper mapper) {
		return RedisCacheConfiguration.defaultCacheConfig().entryTtl(ttl).disableCachingNullValues()
				.prefixCacheNameWith(prefix)
				.serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(mapper, type)));
	}

	/** Separate and dependency-free: caching configurers are created very early. */
	@Configuration(proxyBeanMethods = false)
	static class ErrorHandling implements CachingConfigurer {

		@Override
		public CacheErrorHandler errorHandler() {
			return new FailOpenCacheErrorHandler();
		}
	}
}
