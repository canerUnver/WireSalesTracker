package com.wiresales.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.data.redis.RedisConnectionFailureException;

/** The Redis circuit breaker and the cache wrapper that uses it (no Redis needed). */
class BreakerTest {

	private final AtomicLong now = new AtomicLong(1_000);
	private final RedisCircuitBreaker breaker = new RedisCircuitBreaker(Duration.ofSeconds(30), now::get);

	@Test
	void opensOnConnectivityFailureAndClosesAfterThePeriod() {
		assertThat(breaker.isOpen()).isFalse();
		assertThat(breaker.<String>tryCall("test", () -> {
			throw new RedisConnectionFailureException("down");
		})).isNull();
		assertThat(breaker.isOpen()).isTrue();

		assertThat(breaker.tryCall("test", () -> "skipped")).as("not even called while open").isNull();
		now.addAndGet(Duration.ofSeconds(29).toNanos());
		assertThat(breaker.isOpen()).isTrue();
		now.addAndGet(Duration.ofSeconds(2).toNanos());
		assertThat(breaker.isOpen()).isFalse();
		assertThat(breaker.tryCall("test", () -> "probe")).isEqualTo("probe");
	}

	@Test
	void otherErrorsDoNotOpenTheBreaker() {
		assertThat(breaker.<String>tryCall("test", () -> {
			throw new IllegalStateException("bug");
		})).isNull();
		assertThat(breaker.isOpen()).isFalse();
	}

	@Test
	void cacheReadsAreMissesWhileOpenAndAnEvictionMissedDuringAnOutageClearsTheCacheLater() {
		Cache redis = mock(Cache.class);
		when(redis.getName()).thenReturn("settings");
		BreakerCache cache = new BreakerCache(redis, breaker);
		doThrow(new RedisConnectionFailureException("down")).when(redis).get("all");

		assertThatThrownBy(() -> cache.get("all")).isInstanceOf(RedisConnectionFailureException.class);
		assertThat(breaker.isOpen()).isTrue();

		assertThat(cache.get("all")).isNull();
		cache.put("all", "x");
		cache.evict("all"); // cannot reach Redis: remembered
		verify(redis, never()).put(any(), any());
		verify(redis, never()).evict(any());

		now.addAndGet(Duration.ofSeconds(31).toNanos());
		org.mockito.Mockito.doReturn(null).when(redis).get("all");
		cache.get("all"); // Redis answers again: the possibly stale entry is dropped first
		verify(redis).invalidate();
	}
}
