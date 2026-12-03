package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.BalanceMethod;
import java.time.LocalDate;

/**
 * The order confirmation rule. Required received dates: the advance date if advancePercent > 0, plus the L/C date if
 * the balance method is an L/C (at sight or deferred). When all required dates are in, the order is confirmed on the
 * latest of them; when nothing is required (no advance, no L/C) it is confirmed on the PI date.
 */
public final class QuoteOrderRules {

	private QuoteOrderRules() {
	}

	public static boolean advanceRequired(Integer advancePercent) {
		return advancePercent != null && advancePercent > 0;
	}

	public static boolean lcRequired(BalanceMethod balanceMethod) {
		return balanceMethod == BalanceMethod.LC_AT_SIGHT || balanceMethod == BalanceMethod.LC_DEFERRED;
	}

	/** The confirmation date, or null while a required date (or, if nothing is required, the PI date) is missing. */
	static LocalDate confirmedAt(Integer advancePercent, BalanceMethod balanceMethod, LocalDate piDate,
			LocalDate advanceReceivedAt, LocalDate lcReceivedAt) {
		boolean needAdvance = advanceRequired(advancePercent);
		boolean needLc = lcRequired(balanceMethod);
		if (!needAdvance && !needLc) {
			return piDate;
		}
		if ((needAdvance && advanceReceivedAt == null) || (needLc && lcReceivedAt == null)) {
			return null;
		}
		LocalDate latest = null;
		if (needAdvance) {
			latest = advanceReceivedAt;
		}
		if (needLc && (latest == null || lcReceivedAt.isAfter(latest))) {
			latest = lcReceivedAt;
		}
		return latest;
	}

	/** What an order that awaits confirmation is still missing: PROFORMA (no PI date), ADVANCE, LC (in that order). */
	public static java.util.List<String> missing(LocalDate piDate, Integer advancePercent, BalanceMethod balanceMethod,
			LocalDate advanceReceivedAt, LocalDate lcReceivedAt) {
		java.util.List<String> missing = new java.util.ArrayList<>();
		if (piDate == null) {
			missing.add("PROFORMA");
		}
		if (advanceRequired(advancePercent) && advanceReceivedAt == null) {
			missing.add("ADVANCE");
		}
		if (lcRequired(balanceMethod) && lcReceivedAt == null) {
			missing.add("LC");
		}
		return missing;
	}

	/**
	 * The day an order that waits for confirmation is auto-closed: max(wonAt, piDate, orderRestoredAt) + days, but not
	 * before the start date. Null when an advance or L/C was received (such an order is never auto-closed).
	 */
	public static LocalDate autoCloseOn(LocalDate wonAt, LocalDate piDate, LocalDate restoredAt, LocalDate advanceReceivedAt,
			LocalDate lcReceivedAt, int days, LocalDate startDate) {
		if (wonAt == null || advanceReceivedAt != null || lcReceivedAt != null) {
			return null;
		}
		LocalDate start = wonAt;
		if (piDate != null && piDate.isAfter(start)) {
			start = piDate;
		}
		if (restoredAt != null && restoredAt.isAfter(start)) {
			start = restoredAt;
		}
		LocalDate due = start.plusDays(days);
		return startDate != null && startDate.isAfter(due) ? startDate : due;
	}

	/** An order is "closing soon" 0 to 7 days before {@code autoCloseOn}. */
	public static boolean closingSoon(LocalDate autoCloseOn, LocalDate today) {
		if (autoCloseOn == null) {
			return false;
		}
		long left = java.time.temporal.ChronoUnit.DAYS.between(today, autoCloseOn);
		return left >= 0 && left <= 7;
	}
}
