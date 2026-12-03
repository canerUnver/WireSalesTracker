package com.wiresales;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

/** A clock tests can move, to check expiry rules without waiting. */
public class MutableClock extends Clock {

	private volatile Instant instant;
	private final ZoneId zone;

	public MutableClock(Instant start, ZoneId zone) {
		this.instant = start;
		this.zone = zone;
	}

	public void set(Instant instant) {
		this.instant = instant;
	}

	public void advance(Duration duration) {
		this.instant = this.instant.plus(duration);
	}

	@Override
	public ZoneId getZone() {
		return zone;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return new MutableClock(instant, zone);
	}

	@Override
	public Instant instant() {
		return instant;
	}
}
