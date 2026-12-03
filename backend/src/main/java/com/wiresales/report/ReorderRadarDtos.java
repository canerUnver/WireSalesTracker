package com.wiresales.report;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** R30 Reorder radar. */
public final class ReorderRadarDtos {

	private ReorderRadarDtos() {
	}

	public enum RadarStatus {
		LATE, SEASONAL_LATE, DORMANT, ON_TRACK, IRREGULAR
	}

	/**
	 * {@code medianDaysBetweenWins} and {@code expectedNextOrder} are null under 3 wins; {@code daysLate} is the days
	 * past the expected date (null without one, 0 when not yet due). Tons are 3-decimal strings.
	 */
	public record RadarItem(UUID customerId, String customer, String country, String segment, UUID repId, String rep,
			int winsLast12Months, String wonTonsLast12Months, int winsTotal, LocalDate lastWonAt,
			String medianDaysBetweenWins, LocalDate expectedNextOrder, Integer daysLate, boolean hasOpenQuote,
			LocalDate lastQuoteAt, RadarStatus status) {
	}

	/** Customers with 2+ wins / customers with 1+ win in the trailing 12 months ({@code rate} null without wins). */
	public record RepeatRate(int customersWithWin, int repeatCustomers, String rate) {
	}

	/**
	 * {@code counts} and {@code repeatRate} cover every customer in scope (they feed the status chips) and do not change
	 * with {@code status}, sort or paging; {@code items} is one page of the status-filtered, sorted list and
	 * {@code totalItems} the size of that filtered list.
	 */
	public record ReorderRadarReport(LocalDate asOf, int dormantDays, RepeatRate repeatRate,
			Map<RadarStatus, Integer> counts, List<RadarItem> items, int page, int size, long totalItems) {
	}
}
