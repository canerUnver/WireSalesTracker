package com.wiresales.report;

import com.wiresales.common.ApiException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The validated period of a report: inclusive Istanbul dates plus the bucket size. */
public record ReportPeriod(LocalDate from, LocalDate to, Granularity granularity) {

	static final int MAX_DAY_RANGE = 366;
	/** Longest period of any report or the summary (D26); keeps queries fast. */
	public static final int MAX_YEARS = 5;
	public static final String MAX_RANGE_MESSAGE = "En fazla 5 yıllık dönem seçilebilir.";

	/**
	 * Defaults: the current Istanbul month. A DAY report over more than 366 days, an unsupported granularity or
	 * from after to is a 400 VALIDATION_ERROR.
	 */
	static ReportPeriod parse(LocalDate from, LocalDate to, Granularity granularity, Set<Granularity> allowed,
			Granularity defaultGranularity, LocalDate today) {
		LocalDate f = from != null ? from : today.withDayOfMonth(1);
		LocalDate t = to != null ? to : today.withDayOfMonth(today.lengthOfMonth());
		Granularity g = granularity != null ? granularity : defaultGranularity;
		if (!allowed.contains(g)) {
			throw ApiException.validation("granularity", "Bu rapor için izin verilen değerler: " + allowed.stream().sorted().toList());
		}
		if (f.isAfter(t)) {
			throw ApiException.validation("from", "Başlangıç tarihi bitiş tarihinden sonra olamaz.");
		}
		if (g == Granularity.DAY && ChronoUnit.DAYS.between(f, t) + 1 > MAX_DAY_RANGE) {
			throw ApiException.validation("to", "Günlük raporda en fazla " + MAX_DAY_RANGE + " gün seçilebilir.");
		}
		if (t.isAfter(f.plusYears(MAX_YEARS))) {
			throw ApiException.validation("to", MAX_RANGE_MESSAGE);
		}
		return new ReportPeriod(f, t, g);
	}

	/** Every bucket start from the bucket of {@code from} to the bucket of {@code to}, empty buckets included. */
	List<LocalDate> bucketStarts() {
		List<LocalDate> starts = new ArrayList<>();
		LocalDate last = granularity.bucketStart(to);
		for (LocalDate b = granularity.bucketStart(from); !b.isAfter(last); b = granularity.next(b)) {
			starts.add(b);
		}
		return starts;
	}
}
