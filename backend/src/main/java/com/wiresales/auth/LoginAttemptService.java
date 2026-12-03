package com.wiresales.auth;

import com.wiresales.cache.RedisCircuitBreaker;
import com.wiresales.common.ApiException;
import com.wiresales.setting.AuthSettings;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * Failed-login counters, lockouts and the refresh rate limit, all in Redis with TTLs (keys
 * {@code login:fail|lock:email|ip:{x}}). Only failed logins are counted. Lockout lives only in Redis.
 * <p>
 * If Redis is unreachable everything fails open (login still works, no lockout is enforced) and the shared
 * {@link RedisCircuitBreaker} skips Redis for a while. Failing open is deliberate: a Redis outage must not lock every
 * rep out of the app; the price is that brute-force protection is off until Redis is back.
 */
@Component
public class LoginAttemptService {

	private static final Duration REFRESH_WINDOW = Duration.ofMinutes(1);

	/**
	 * INCR and EXPIRE in one atomic step. {@code NX} sets the TTL only when the key has none, so the window starts at
	 * the first hit and a counter can never survive without a TTL (a crash between two separate commands used to leave
	 * a permanent lockout counter).
	 */
	private static final DefaultRedisScript<Long> INCR_WITH_TTL = new DefaultRedisScript<>(
			"local n = redis.call('INCR', KEYS[1]) redis.call('EXPIRE', KEYS[1], ARGV[1], 'NX') return n", Long.class);

	private final StringRedisTemplate redis;
	private final AuthSettings settings;
	private final RedisCircuitBreaker breaker;

	public LoginAttemptService(StringRedisTemplate redis, AuthSettings settings, RedisCircuitBreaker breaker) {
		this.redis = redis;
		this.settings = settings;
		this.breaker = breaker;
	}

	/** Throws 429 TOO_MANY_ATTEMPTS if the email or the IP is locked, even if the password would be right. */
	public void assertLoginAllowed(String normalizedEmail, String ip) {
		Long retry = breaker.tryCall("checking the login lock",
				() -> Math.max(remaining(lockKey("email", normalizedEmail)), remaining(lockKey("ip", ip))));
		if (retry != null && retry > 0) {
			throw ApiException.tooManyAttempts(retry);
		}
	}

	/** Counts one failed login for the email (whether or not it exists) and for the IP; locks at the limits. */
	public void recordFailure(String normalizedEmail, String ip) {
		breaker.tryRun("recording a failed login", () -> {
			Duration window = settings.loginLock();
			count("email", normalizedEmail, settings.loginMaxFailuresPerEmail(), window);
			count("ip", ip, settings.loginMaxFailuresPerIp(), window);
		});
	}

	/** Clears the failure counter and any lock for the email (successful login, manager reset, recovery). */
	public void clearEmail(String normalizedEmail) {
		breaker.tryRun("clearing the email lock",
				() -> redis.delete(List.of(failKey("email", normalizedEmail), lockKey("email", normalizedEmail))));
	}

	/** Refresh endpoint limit: at most N calls per minute per IP. Throws 429. */
	public void assertRefreshAllowed(String ip) {
		Long retry = breaker.tryCall("checking the refresh rate limit", () -> {
			String key = "refresh:rate:ip:" + ip;
			Long n = incrementWithTtl(key, REFRESH_WINDOW);
			return n != null && n > settings.refreshMaxPerMinutePerIp() ? Math.max(1, remaining(key)) : 0L;
		});
		if (retry != null && retry > 0) {
			throw ApiException.tooManyAttempts(retry);
		}
	}

	private void count(String kind, String subject, int max, Duration window) {
		String fail = failKey(kind, subject);
		Long n = incrementWithTtl(fail, window);
		if (n != null && n >= max) {
			redis.opsForValue().set(lockKey(kind, subject), "1", window);
			redis.delete(fail);
		}
	}

	private Long incrementWithTtl(String key, Duration ttl) {
		return redis.execute(INCR_WITH_TTL, List.of(key), Long.toString(Math.max(1, ttl.toSeconds())));
	}

	private long remaining(String key) {
		Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
		return ttl == null || ttl < 0 ? 0 : Math.max(ttl, 1);
	}

	private static String failKey(String kind, String subject) {
		return "login:fail:" + kind + ":" + limit(subject);
	}

	private static String lockKey(String kind, String subject) {
		return "login:lock:" + kind + ":" + limit(subject);
	}

	/** Emails come from unauthenticated input: cap the key size. */
	private static String limit(String subject) {
		return subject.length() > 200 ? subject.substring(0, 200) : subject;
	}
}
