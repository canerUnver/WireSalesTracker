package com.wiresales.cache;

import java.time.Duration;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/**
 * One simple circuit breaker shared by every Redis user (reference-data cache, login/refresh counters, current-user
 * cache). After a connectivity failure Redis is skipped for {@code app.redis.breaker-open-seconds} (default 30)
 * instead of paying the connect/command timeout (500 ms) on every call; the first call after that period is the probe.
 * <p>
 * The failure is logged once per opening (not once per skipped call). Callers treat a skipped or failed call as "Redis
 * has no answer" and fall back to PostgreSQL (cache) or let the request through (rate limiting, fail-open).
 */
@Component
public class RedisCircuitBreaker {

	private static final Logger log = LoggerFactory.getLogger(RedisCircuitBreaker.class);

	private final long openNanos;
	private final LongSupplier nanoClock;
	/** Value of {@link #nanoClock} until which Redis is skipped; 0 = never opened. */
	private volatile long openUntil;

	@Autowired
	public RedisCircuitBreaker(@Value("${app.redis.breaker-open-seconds:30}") long openSeconds) {
		this(Duration.ofSeconds(openSeconds), System::nanoTime);
	}

	RedisCircuitBreaker(Duration open, LongSupplier nanoClock) {
		this.openNanos = open.toNanos();
		this.nanoClock = nanoClock;
	}

	public boolean isOpen() {
		long until = openUntil;
		return until != 0 && nanoClock.getAsLong() - until < 0;
	}

	/** Records a connectivity failure and skips Redis for the open period. Logs only when the breaker opens. */
	public void onFailure(String action, Throwable e) {
		boolean wasOpen = isOpen();
		long until = nanoClock.getAsLong() + openNanos;
		openUntil = until == 0 ? 1 : until;
		if (!wasOpen) {
			log.error("Redis unavailable while {}; skipping Redis for {} s (requests fall back to the database / fail open)",
					action, Duration.ofNanos(openNanos).toSeconds(), e);
		}
	}

	/** Redis connection, timeout and command errors count as an outage; (de)serialization problems do not. */
	public static boolean isConnectivityFailure(Throwable e) {
		return e instanceof DataAccessException;
	}

	/**
	 * Runs a Redis operation. Returns {@code null} when the breaker is open or the operation failed (the failure is
	 * logged and may open the breaker); never throws for Redis problems.
	 */
	public <T> T tryCall(String action, Supplier<T> operation) {
		if (isOpen()) {
			return null;
		}
		try {
			return operation.get();
		}
		catch (RuntimeException e) {
			if (isConnectivityFailure(e)) {
				onFailure(action, e);
			}
			else {
				log.error("Unexpected error while {}; ignoring Redis for this call", action, e);
			}
			return null;
		}
	}

	public void tryRun(String action, Runnable operation) {
		tryCall(action, () -> {
			operation.run();
			return Boolean.TRUE;
		});
	}
}
