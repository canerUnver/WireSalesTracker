package com.wiresales.customer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Repository fragment: one page of customer ids sorted and cut by PostgreSQL (ICU collation {@code tr_icu} for text,
 * ties broken like {@link java.util.UUID#compareTo}), plus the total and the per-customer quote statistics. Replaces
 * loading every visible customer and sorting in the JVM.
 */
public interface CustomerNamePaging {

	/** Last-quote presets: within 30 / 90 days, older than 180 days, or no sent quote at all. */
	enum LastQuote {
		D30, D90, OVER_180, NEVER
	}

	/** Sort keys of the customer list (default NAME). */
	enum SortKey {
		NAME, COUNTRY, LAST_QUOTE_AT, LAST_WON_AT, OPEN_QUOTE_COUNT, WON_TONS_12M
	}

	/**
	 * @param ownerId restrict to one owner (a rep, or a manager's filter); null = all customers
	 * @param normalizedKey searchKey of the user's text, or null/empty for no text filter; "contains" match, wildcards literal
	 * @param countryCode upper-case ISO code or null
	 * @param segment {@link Customer.Segment} name or null
	 * @param openQuotes true = at least one open quote, false = none, null = any
	 * @param lastQuote preset on the latest sent (non-superseded) quote, or null
	 */
	record Filter(UUID ownerId, String normalizedKey, String countryCode, String segment, Boolean openQuotes,
			LastQuote lastQuote) {
	}

	/** Quote statistics of one customer. {@code wonTons12m} sums the tons of quotes won in the last 12 months. */
	record Stats(int openQuoteCount, LocalDate lastQuoteAt, LocalDate lastWonAt, BigDecimal wonTons12m,
			boolean wonTons12mIncomplete) {
	}

	List<UUID> pageIds(Filter filter, SortKey sort, boolean desc, LocalDate today, int limit, long offset);

	long count(Filter filter, LocalDate today);

	/** Statistics of the given customers (a customer without quotes is absent from the map). */
	Map<UUID, Stats> stats(Collection<UUID> ids, LocalDate today);

	/** Distinct country codes of the visible customers, A to Z. */
	List<String> countries(UUID ownerId);

	/** Distinct segments in use among the visible customers. */
	List<String> segments(UUID ownerId);
}
