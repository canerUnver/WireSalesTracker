package com.wiresales.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class BusinessClockTest {

	@Test
	void todayIsTheIstanbulDateNotTheUtcDate() {
		// 22:30 UTC on 8 November is 01:30 on 9 November in Istanbul (UTC+3, no daylight saving).
		Instant now = Instant.parse("2026-11-08T22:30:00Z");
		BusinessClock clock = new BusinessClock(Clock.fixed(now, BusinessClock.ZONE));

		assertThat(clock.today()).isEqualTo(LocalDate.of(2026, 11, 9));
		assertThat(clock.now()).isEqualTo(now);
	}
}
