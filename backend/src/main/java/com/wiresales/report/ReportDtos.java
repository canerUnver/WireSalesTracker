package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Response bodies of the reports. Money and tons are strings with a fixed scale (money 2, tons 3). */
public final class ReportDtos {

	private ReportDtos() {
	}

	/** A money total in one currency. Totals are never summed across currencies. */
	public record MoneyAmount(Currency currency, String value) {
	}

	/** Tons of one product category from line-level estimated tons; tonsIncomplete = some lines have unknown tons. */
	public record CategoryTons(ProductCategory productCategory, String tons, boolean tonsIncomplete, int lineCount,
			int unknownTonsLineCount) {
	}

	/** Counts by days since sentAt: 0-3, 4-7, 8-14, 15-30 and 30+ (31 days or more). */
	public record AgeBuckets(int days0to3, int days4to7, int days8to14, int days15to30, int days30plus) {
	}

	/**
	 * R2 Open pipeline (snapshot of asOf, Istanbul date). openTons is the sum over lines with known tons: when
	 * tonsIncomplete it is a lower bound (the "at least" rule), never estimated. Container estimates are deliberately
	 * absent (load factors differ per category).
	 */
	public record OpenPipelineReport(
			LocalDate asOf,
			int openCount,
			Map<QuoteStatus, Integer> countByStatus,
			String openTons,
			boolean tonsIncomplete,
			int incompleteQuoteCount,
			List<MoneyAmount> openValue,
			int expiringSoonCount,
			int followUpOverdueCount,
			int freightExpiredCount,
			AgeBuckets ageBuckets,
			int draftCount,
			List<CategoryTons> tonsByCategory) {
	}
}
