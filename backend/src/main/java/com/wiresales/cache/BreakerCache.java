package com.wiresales.cache;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

/**
 * Wraps a Redis cache with the shared {@link RedisCircuitBreaker}: while Redis is skipped, reads are misses and writes
 * are dropped, so no call pays the connection timeout.
 * <p>
 * An eviction that cannot reach Redis would leave a stale entry that comes back to life when Redis returns. Such a
 * cache is marked {@code stale} and cleared before its next use once Redis answers again.
 * <p>
 * Connectivity errors on reads and writes are rethrown (after opening the breaker) so {@link FailOpenCacheErrorHandler}
 * treats them as a miss; evictions never throw because they also run in an after-commit callback, where an exception
 * would be reported to the caller of a write that already succeeded.
 */
final class BreakerCache implements Cache {

	private final Cache delegate;
	private final RedisCircuitBreaker breaker;
	private volatile boolean stale;

	BreakerCache(Cache delegate, RedisCircuitBreaker breaker) {
		this.delegate = delegate;
		this.breaker = breaker;
	}

	@Override
	public String getName() {
		return delegate.getName();
	}

	@Override
	public Object getNativeCache() {
		return delegate.getNativeCache();
	}

	@Override
	public ValueWrapper get(Object key) {
		if (!usable()) {
			return null;
		}
		return guarded("reading cache " + getName(), () -> delegate.get(key));
	}

	@Override
	public <T> T get(Object key, Class<T> type) {
		if (!usable()) {
			return null;
		}
		return guarded("reading cache " + getName(), () -> delegate.get(key, type));
	}

	@Override
	public <T> T get(Object key, Callable<T> valueLoader) {
		if (!usable()) {
			return load(valueLoader);
		}
		return guarded("reading cache " + getName(), () -> delegate.get(key, valueLoader));
	}

	@Override
	public void put(Object key, Object value) {
		if (!usable()) {
			return;
		}
		guarded("writing cache " + getName(), () -> {
			delegate.put(key, value);
			return null;
		});
	}

	@Override
	public void evict(Object key) {
		if (breaker.isOpen()) {
			stale = true;
			return;
		}
		try {
			delegate.evict(key);
		}
		catch (RuntimeException e) {
			stale = true;
			if (RedisCircuitBreaker.isConnectivityFailure(e)) {
				breaker.onFailure("evicting cache " + getName(), e);
			}
		}
	}

	@Override
	public void clear() {
		if (breaker.isOpen()) {
			stale = true;
			return;
		}
		try {
			delegate.invalidate(); // synchronous (RedisCache.clear() may be asynchronous)
		}
		catch (RuntimeException e) {
			stale = true;
			if (RedisCircuitBreaker.isConnectivityFailure(e)) {
				breaker.onFailure("clearing cache " + getName(), e);
			}
		}
	}

	/** False while Redis is skipped; also repairs a cache that missed evictions during an outage. */
	private boolean usable() {
		if (breaker.isOpen()) {
			return false;
		}
		if (stale) {
			try {
				delegate.invalidate(); // synchronous (RedisCache.clear() may be asynchronous)
				stale = false;
			}
			catch (RuntimeException e) {
				if (RedisCircuitBreaker.isConnectivityFailure(e)) {
					breaker.onFailure("clearing cache " + getName(), e);
				}
				return false;
			}
		}
		return true;
	}

	private <T> T guarded(String action, Supplier<T> operation) {
		try {
			return operation.get();
		}
		catch (RuntimeException e) {
			if (RedisCircuitBreaker.isConnectivityFailure(e)) {
				breaker.onFailure(action, e);
			}
			throw e;
		}
	}

	private static <T> T load(Callable<T> loader) {
		try {
			return loader.call();
		}
		catch (RuntimeException e) {
			throw e;
		}
		catch (Exception e) {
			throw new ValueRetrievalException(null, loader, e);
		}
	}

	/** Hands out one {@link BreakerCache} per cache of the wrapped manager. */
	static final class Manager implements CacheManager {

		private final CacheManager delegate;
		private final RedisCircuitBreaker breaker;
		private final Map<String, Cache> caches = new ConcurrentHashMap<>();

		Manager(CacheManager delegate, RedisCircuitBreaker breaker) {
			this.delegate = delegate;
			this.breaker = breaker;
		}

		@Override
		public Cache getCache(String name) {
			Cache existing = caches.get(name);
			if (existing != null) {
				return existing;
			}
			Cache target = delegate.getCache(name);
			if (target == null) {
				return null;
			}
			return caches.computeIfAbsent(name, n -> new BreakerCache(target, breaker));
		}

		@Override
		public Collection<String> getCacheNames() {
			return delegate.getCacheNames();
		}
	}
}
