package com.wiresales.common;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/**
 * The one place that answers "today" and "now". The business zone is Europe/Istanbul; timestamps are stored as UTC
 * timestamptz, and plain dates mean the Istanbul calendar date. Tests inject a fixed or mutable {@link Clock}.
 */
@Component
public class BusinessClock {

	public static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

	private final Clock clock;

	public BusinessClock(Clock clock) {
		this.clock = clock;
	}

	public Instant now() {
		return clock.instant();
	}

	/** Business date: today in Istanbul. */
	public LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), ZONE);
	}

	public Clock clock() {
		return clock;
	}
}
