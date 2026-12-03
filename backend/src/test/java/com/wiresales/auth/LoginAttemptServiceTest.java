package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.wiresales.cache.RedisCircuitBreaker;
import com.wiresales.setting.AuthSettings;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class LoginAttemptServiceTest {

	@Test
	void everythingFailsOpenWhenRedisIsDown() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		when(redis.getExpire(anyString(), any(TimeUnit.class))).thenThrow(new RedisConnectionFailureException("down"));
		when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));
		when(redis.execute(any(RedisScript.class), anyList(), any(Object[].class)))
				.thenThrow(new RedisConnectionFailureException("down"));
		when(redis.delete(org.mockito.ArgumentMatchers.<java.util.Collection<String>>any()))
				.thenThrow(new RedisConnectionFailureException("down"));
		AuthSettings settings = mock(AuthSettings.class);
		when(settings.loginLock()).thenReturn(Duration.ofMinutes(15));
		// Zero-length open period: every call really hits the (failing) mock.
		LoginAttemptService service = new LoginAttemptService(redis, settings, new RedisCircuitBreaker(0));

		assertThatCode(() -> service.assertLoginAllowed("a@b.c", "1.1.1.1")).doesNotThrowAnyException();
		assertThatCode(() -> service.recordFailure("a@b.c", "1.1.1.1")).doesNotThrowAnyException();
		assertThatCode(() -> service.clearEmail("a@b.c")).doesNotThrowAnyException();
		assertThatCode(() -> service.assertRefreshAllowed("1.1.1.1")).doesNotThrowAnyException();
	}

	@Test
	void afterOneFailureRedisIsSkippedInsteadOfTimingOutAgain() {
		StringRedisTemplate redis = mock(StringRedisTemplate.class);
		when(redis.getExpire(anyString(), any(TimeUnit.class))).thenThrow(new RedisConnectionFailureException("down"));
		AuthSettings settings = mock(AuthSettings.class);
		LoginAttemptService service = new LoginAttemptService(redis, settings, new RedisCircuitBreaker(30));

		service.assertLoginAllowed("a@b.c", "1.1.1.1"); // fails once, opens the breaker
		service.assertLoginAllowed("a@b.c", "1.1.1.1");
		service.recordFailure("a@b.c", "1.1.1.1");
		service.assertRefreshAllowed("1.1.1.1");
		service.clearEmail("a@b.c");

		verify(redis, times(1)).getExpire(anyString(), any(TimeUnit.class));
		verifyNoMoreInteractions(redis);
	}

	private static List<String> anyList() {
		return org.mockito.ArgumentMatchers.anyList();
	}
}
