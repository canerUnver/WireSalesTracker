package com.wiresales.report;

import com.wiresales.report.SalesReportDtos.Period;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Response bodies of R21 Price discipline and R22 Price map. Prices and percentages are strings. */
public final class PriceReportDtos {

	private PriceReportDtos() {
	}

	public record BelowFloor(int approved, int notRequired) {
	}

	/** Decided lines (won, lost or expired; re-quoted and our-side excluded) and the share that was won. */
	public record WinRateSplit(int decided, int won, String winRate) {
	}

	/**
	 * Discount against the list price over lines that were checked when sent (freight-included and unknown-weight lines
	 * are not checked). A negative discount means a price above the list.
	 */
	public record DisciplineFigures(int lines, String medianDiscountPct, String p80DiscountPct, BelowFloor belowFloor,
			WinRateSplit discounted, WinRateSplit notDiscounted, int quotesWithPriceListChanged) {
	}

	public record RepDiscipline(UUID repId, String repName, boolean active, DisciplineFigures figures) {
	}

	public record KeyDiscipline(String key, DisciplineFigures figures) {
	}

	public record PriceDisciplineReport(Period period, DisciplineFigures overall, List<RepDiscipline> reps,
			List<KeyDiscipline> categories, List<KeyDiscipline> countries) {
	}

	/** IQR = p75 - p25; {@code spreadFlag}: (max - min) / median above pricing.spreadFlagPct (needs 2 or more lines). */
	public record PriceStats(int n, String median, String min, String max, String iqr, boolean spreadFlag) {
	}

	/**
	 * One group. For a rep the stats cover own lines and {@code groupMedianQuoted / groupMedianWon} are the anonymised
	 * median of all reps; for a manager they equal the stats median.
	 */
	public record PriceGroup(String category, String country, String currency, String incotermGroup,
			String diameterBand, String coating, PriceStats quoted, PriceStats won, String groupMedianQuoted,
			String groupMedianWon) {
	}

	public record PriceMapBucket(LocalDate bucketStart, List<PriceGroup> groups) {
	}

	public record PriceMapReport(Period period, List<PriceMapBucket> buckets) {
	}
}
