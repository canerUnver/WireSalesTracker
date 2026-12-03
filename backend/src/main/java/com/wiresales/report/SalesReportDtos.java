package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.FollowUpChannel;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.report.ReportDtos.MoneyAmount;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Response bodies of R1, R3, R4 and R5. Money and tons are strings (money scale 2, tons scale 3). */
public final class SalesReportDtos {

	private SalesReportDtos() {
	}

	public record Period(LocalDate from, LocalDate to, Granularity granularity) {
	}

	/** Tons known from lines; {@code incomplete} quotes have unknown-tons lines, so the client shows "at least". */
	public record Tons(String tons, int incomplete) {
	}

	/** Count, tons and value per currency (never summed across currencies). */
	public record Figures(int count, Tons tons, List<MoneyAmount> value) {
	}

	public record BucketFigures(LocalDate bucketStart, Figures figures) {
	}

	public record Page<T>(List<T> items, int page, int size, long totalItems) {
	}

	/** Average won price per ton for one product category and currency, from won lines with known tons. */
	public record PricePerTon(ProductCategory productCategory, Currency currency, String pricePerTon, int n) {
	}

	// ------------------------------------------------------------------------- R3

	public record PartialShortfall(Tons tons, List<MoneyAmount> value) {
	}

	public record WonSummary(Figures won, int partialWinCount, PartialShortfall partialShortfall, Figures confirmed,
			Figures cancelled, Figures autoClosed) {
	}

	public record CountryFigures(String country, Figures figures) {
	}

	public record WonItem(UUID quoteId, String quoteNo, UUID customerId, String customer, String country, UUID repId, String rep,
			LocalDate wonAt, String wonTons, boolean wonTonsIncomplete, String wonValue, Currency currency,
			Incoterm incoterm, String namedPlace, Integer advancePercent, String balanceMethod, String paymentNote,
			Integer leadTimeWeeksMin, Integer leadTimeWeeksMax, String orderReference, boolean partial) {
	}

	public record WonReport(Period period, WonSummary summary, List<BucketFigures> buckets,
			List<CountryFigures> countries, List<PricePerTon> pricePerTon, Page<WonItem> list) {
	}

	// ------------------------------------------------------------------------- R23

	public record CancelledReason(String reason, int count, Tons tons) {
	}

	/**
	 * One rep (or the overall row, no repId). {@code confirmedShare} = confirmed / won by count (4 decimals, null with
	 * no wins); a cancelled order is still a win, so it counts in {@code won} and not in {@code confirmed}.
	 */
	public record OrderRow(UUID repId, String repName, boolean active, Figures won, Figures confirmed,
			String confirmedShare, String medianDaysToConfirm, int medianN, Figures cancelled,
			List<CancelledReason> cancelledByReason, List<OrderBucket> buckets) {
	}

	public record OrderBucket(LocalDate bucketStart, Figures won, Figures confirmed) {
	}

	/**
	 * Age = days since wonAt; {@code overdue} = more than order.confirmationAlertDays. {@code missing}: PROFORMA, ADVANCE,
	 * LC (see QuoteOrderRules.missing); {@code advanceRequired} / {@code lcRequired} as on the quote's order.
	 */
	public record AwaitingItem(UUID quoteId, String quoteNo, String customer, String country, UUID repId, String rep,
			LocalDate wonAt, int daysSinceWon, boolean overdue, String wonTons, boolean wonTonsIncomplete,
			String wonValue, Currency currency, String piNo, boolean advanceRequired, boolean lcRequired,
			java.util.List<String> missing, LocalDate autoCloseOn, boolean autoClosingSoon) {
	}

	/**
	 * {@code awaiting} is one page of the awaiting list (sorted, see the endpoint); {@code awaitingPage},
	 * {@code awaitingSize} and {@code awaitingTotalItems} describe that page. The tiles ({@code overall}, {@code reps})
	 * do not depend on paging.
	 */
	public record OrderConfirmationReport(Period period, OrderRow overall, List<OrderRow> reps,
			List<AwaitingItem> awaiting, int awaitingPage, int awaitingSize, long awaitingTotalItems) {
	}

	// ------------------------------------------------------------------------- R4

	/**
	 * Missed (LOST + EXPIRED by missedAt) without re-quoted quotes, which are counted separately in requoted.
	 * ourSide = missed because of our own side (included in the figures, excluded from win rates).
	 */
	public record MissedSummary(Figures missed, Figures lost, Figures expired, int requoted, int ourSide,
			int expiredNotClosed, int recoverable, int withoutFollowUp, List<MissedCurrency> missedByCurrency) {
	}

	/** Missed quotes of one currency (never summed across currencies): count, tons (tonsIncomplete = quotes with unknown tons) and value. */
	public record MissedCurrency(Currency currency, int count, String tons, int tonsIncomplete, String value) {
	}

	public record MissedBucket(LocalDate bucketStart, Figures missed, int lost, int expired) {
	}

	public record ReasonFigures(String reason, boolean ourSide, int count, Tons tons) {
	}

	public record MissedItem(UUID quoteId, String quoteNo, UUID customerId, String customer, String country, UUID repId, String rep,
			LocalDate missedAt, QuoteStatus status, String reason, boolean ourSide, boolean requoted,
			String competitorOrigin, String competitorPrice, String tons, boolean tonsIncomplete, String value,
			Currency currency) {
	}

	public record FilterRep(UUID repId, String repName) {
	}

	/** Distinct values present in the period (rep scope applied, other filters not), to build the filter drop-downs. */
	public record MissedFilterOptions(List<String> reasons, List<String> competitorOrigins, List<String> countries,
			List<FilterRep> reps) {
	}

	public record MissedReport(Period period, MissedSummary summary, List<MissedBucket> buckets,
			List<ReasonFigures> reasons, MissedFilterOptions filterOptions, Page<MissedItem> list) {
	}

	// ------------------------------------------------------------------------- R1

	/**
	 * Win rates are ratios with 4 decimals ("0.5000"), null when fewer than 5 quotes were decided. tonsWinRate is capped
	 * at 1.0 (tonsWinRateRaw is not). medianDaysToWin is calendar days from sentAt to wonAt.
	 */
	public record WinRates(int decided, String winRate, String winRateExclExpired, String tonsWinRate,
			String tonsWinRateRaw, String medianDaysToWin, int medianDaysToWinN) {
	}

	public record MissedFigures(Figures missed, Figures lost, Figures expired, int requoted) {
	}

	/** Metrics of one rep for a bucket or overall. rates is null for buckets of WEEK granularity. */
	public record RepMetrics(Figures sent, int followUpsLogged, Figures won, MissedFigures missed, WinRates rates) {
	}

	public record RepBucket(LocalDate bucketStart, RepMetrics metrics) {
	}

	public record RepRow(UUID repId, String repName, boolean active, RepMetrics overall, List<RepBucket> buckets,
			List<PricePerTon> pricePerTon) {
	}

	public record RepPerformanceReport(Period period, List<RepRow> reps) {
	}

	// ------------------------------------------------------------------------- R5

	public record Overdue(int count, String medianDaysOverdue) {
	}

	public record BucketCount(LocalDate bucketStart, int count) {
	}

	public record FollowUpsLogged(int total, Map<FollowUpChannel, Integer> byChannel, List<BucketCount> buckets) {
	}

	public record BusinessDays(String median, int n) {
	}

	/** {@code percent} is in percentage points ("21.9", kept for compatibility); {@code ratio} is a 0 to 1 ratio string ("0.2190"). Both null without expired quotes. */
	public record ExpiredWithoutContact(int count, int expired, String percent, String ratio) {
	}

	public record FollowUpRow(UUID repId, String repName, boolean active, Overdue overdueNow,
			FollowUpsLogged followUpsLogged, BusinessDays medianBusinessDaysToFirstFollowUp,
			ExpiredWithoutContact expiredWithoutContact, int decidedQuotes, String followUpsPerDecidedQuote) {
	}

	public record FollowUpReport(Period period, LocalDate asOf, List<FollowUpRow> reps) {
	}
}
