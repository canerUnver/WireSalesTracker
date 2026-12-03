package com.wiresales.report;

import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportDtos.Tons;
import java.time.LocalDate;
import java.util.List;

/** Bodies of the chart reports of the web redesign (BE-15, BE-16). Tons are strings with 3 decimals; never money. */
public final class ChartReportDtos {

	private ChartReportDtos() {
	}

	/** One calendar month ({@code month} is its first day): won tons by wonAt and missed tons by missedAt. */
	public record MonthTons(LocalDate month, Tons won, Tons missed) {
	}

	public record MonthlyTonsReport(Period period, List<MonthTons> months) {
	}

	/** Quotes of the cohort: how many, their tons and how many of them have lines of unknown weight. */
	public record QuotedSegment(int count, String tons, int incomplete) {
	}

	/**
	 * Missed tons: LOST and EXPIRED quotes plus the unwon part of partial wins; {@code partialShortfall} is that part
	 * alone ("kısmi kazanımda kalan", Q88) and is already inside {@code tons}.
	 */
	public record MissedSegment(String tons, int incomplete, Tons partialShortfall) {
	}

	/**
	 * BE-16. The cohort is the quotes sent in the period (one entry per quote chain: superseded revisions and quotes
	 * that were re-quoted are left out). won + missed + open + other = quoted, in tons.
	 */
	public record QuotedOutcomeReport(Period period, QuotedSegment quoted, Tons won, MissedSegment missed, Tons open,
			Tons other) {
	}
}
