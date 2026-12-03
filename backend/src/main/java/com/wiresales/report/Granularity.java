package com.wiresales.report;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/** Bucket size of a report. WEEK is ISO (Monday start). */
public enum Granularity {
	DAY("day"), WEEK("week"), MONTH("month"), QUARTER("quarter"), YEAR("year");

	private final String sqlUnit;

	Granularity(String sqlUnit) {
		this.sqlUnit = sqlUnit;
	}

	/** The PostgreSQL date_trunc unit; one of four fixed literals, so it is safe to inline in SQL. */
	public String sqlUnit() {
		return sqlUnit;
	}

	public LocalDate bucketStart(LocalDate d) {
		return switch (this) {
			case DAY -> d;
			case WEEK -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
			case MONTH -> d.withDayOfMonth(1);
			case QUARTER -> d.withMonth((d.getMonthValue() - 1) / 3 * 3 + 1).withDayOfMonth(1);
			case YEAR -> d.withDayOfYear(1);
		};
	}

	public LocalDate next(LocalDate bucketStart) {
		return switch (this) {
			case DAY -> bucketStart.plusDays(1);
			case WEEK -> bucketStart.plusWeeks(1);
			case MONTH -> bucketStart.plusMonths(1);
			case QUARTER -> bucketStart.plusMonths(3);
			case YEAR -> bucketStart.plusYears(1);
		};
	}
}
