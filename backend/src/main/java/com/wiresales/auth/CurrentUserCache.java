package com.wiresales.auth;

import com.wiresales.cache.RedisCircuitBreaker;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import com.wiresales.user.UserRepository;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Loads the {@link CurrentUser} from Postgres and caches it in Redis (key {@code user:{id}}) for 60 seconds.
 * Redis problems never break a request: the cache is skipped (the shared {@link RedisCircuitBreaker} avoids the
 * timeout on every call) and the database answers. An eviction missed during an outage is bounded by the 60 s TTL.
 */
@Component
public class CurrentUserCache {

	static final Duration TTL = Duration.ofSeconds(60);

	/** Writes the hash and its TTL in one atomic step, so an entry never exists without an expiry. */
	private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>(
			"redis.call('HSET', KEYS[1], 'fullName', ARGV[2], 'role', ARGV[3], 'active', ARGV[4], 'mustChange', ARGV[5]) "
					+ "redis.call('EXPIRE', KEYS[1], ARGV[1]) return 1",
			Long.class);

	private final StringRedisTemplate redis;
	private final UserRepository users;
	private final RedisCircuitBreaker breaker;

	public CurrentUserCache(StringRedisTemplate redis, UserRepository users, RedisCircuitBreaker breaker) {
		this.redis = redis;
		this.users = users;
		this.breaker = breaker;
	}

	public Optional<CurrentUser> load(UUID id) {
		String key = key(id);
		Map<Object, Object> hash = breaker.tryCall("reading the user cache", () -> redis.opsForHash().entries(key));
		if (hash != null && !hash.isEmpty()) {
			return Optional.of(new CurrentUser(id, (String) hash.get("fullName"), Role.valueOf((String) hash.get("role")),
					Boolean.parseBoolean((String) hash.get("active")),
					Boolean.parseBoolean((String) hash.get("mustChange"))));
		}
		Optional<CurrentUser> fromDb = users.findById(id).map(CurrentUserCache::toCurrentUser);
		fromDb.ifPresent(u -> store(key, u));
		return fromDb;
	}

	/**
	 * Evicts the user now and again after the surrounding transaction commits, so a request that re-cached the old
	 * values in between is corrected.
	 */
	public void evict(UUID id) {
		delete(id);
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					delete(id);
				}
			});
		}
	}

	static CurrentUser toCurrentUser(AppUser u) {
		return new CurrentUser(u.getId(), u.getFullName(), u.getRole(), u.isActive(), u.isMustChangePassword());
	}

	private void store(String key, CurrentUser u) {
		breaker.tryRun("writing the user cache", () -> redis.execute(STORE, List.of(key), Long.toString(TTL.toSeconds()),
				u.fullName(), u.role().name(), Boolean.toString(u.active()), Boolean.toString(u.mustChangePassword())));
	}

	private void delete(UUID id) {
		breaker.tryRun("evicting the user cache", () -> redis.delete(key(id)));
	}

	private static String key(UUID id) {
		return "user:" + id;
	}
}
