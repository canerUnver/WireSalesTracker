package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.MutableClock;
import com.wiresales.common.BusinessClock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

	private static final String SECRET = "unit-test-secret-unit-test-secret-1234";
	private final MutableClock clock = new MutableClock(Instant.parse("2026-11-09T09:00:00Z"), BusinessClock.ZONE);

	@Test
	void startupFailsWithoutASecretOrWithAShortOne() {
		assertThatThrownBy(() -> new JwtService("", clock)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("APP_JWT_SECRET");
		assertThatThrownBy(() -> new JwtService(null, clock)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new JwtService("x".repeat(31), clock)).isInstanceOf(IllegalStateException.class);
		new JwtService("x".repeat(32), clock);
	}

	@Test
	void roundTripsTheUserIdUntilExpiry() {
		JwtService jwt = new JwtService(SECRET, clock);
		UUID id = UUID.randomUUID();
		String token = jwt.issue(id, "REP", Duration.ofMinutes(15));

		assertThat(jwt.verify(token)).isEqualTo(id);
		clock.advance(Duration.ofMinutes(15));
		assertThatThrownBy(() -> jwt.verify(token)).isInstanceOfSatisfying(JwtService.InvalidTokenException.class,
				e -> assertThat(e.isExpired()).isTrue());
	}

	@Test
	void rejectsTamperedAndForeignTokens() {
		JwtService jwt = new JwtService(SECRET, clock);
		JwtService other = new JwtService("another-secret-another-secret-12345", clock);
		String token = jwt.issue(UUID.randomUUID(), "MANAGER", Duration.ofMinutes(15));

		assertThatThrownBy(() -> other.verify(token)).isInstanceOfSatisfying(JwtService.InvalidTokenException.class,
				e -> assertThat(e.isExpired()).isFalse());
		assertThatThrownBy(() -> jwt.verify(token + "x")).isInstanceOf(JwtService.InvalidTokenException.class);
		assertThatThrownBy(() -> jwt.verify("garbage")).isInstanceOf(JwtService.InvalidTokenException.class);
	}
}
