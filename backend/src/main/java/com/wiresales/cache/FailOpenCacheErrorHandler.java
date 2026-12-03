package com.wiresales.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

/**
 * A cache problem never fails a request: the method simply runs against PostgreSQL. Connectivity failures were already
 * logged (once per opening) by {@link RedisCircuitBreaker}, so they are not logged again here. An entry that cannot be
 * read (for example written by an older code version) is evicted so it is rebuilt from the database.
 */
final class FailOpenCacheErrorHandler implements CacheErrorHandler {

	private static final Logger log = LoggerFactory.getLogger(FailOpenCacheErrorHandler.class);

	@Override
	public void handleCacheGetError(RuntimeException e, Cache cache, Object key) {
		if (!RedisCircuitBreaker.isConnectivityFailure(e)) {
			log.warn("Unreadable entry {} in cache {}; evicting it and using the database", key, cache.getName(), e);
			cache.evict(key);
		}
	}

	@Override
	public void handleCachePutError(RuntimeException e, Cache cache, Object key, Object value) {
		if (!RedisCircuitBreaker.isConnectivityFailure(e)) {
			log.warn("Could not write entry {} to cache {}", key, cache.getName(), e);
		}
	}

	@Override
	public void handleCacheEvictError(RuntimeException e, Cache cache, Object key) {
		log.warn("Could not evict entry {} from cache {}", key, cache.getName(), e);
	}

	@Override
	public void handleCacheClearError(RuntimeException e, Cache cache) {
		log.warn("Could not clear cache {}", cache.getName(), e);
	}
}
