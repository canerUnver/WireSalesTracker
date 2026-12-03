package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.report.SalesReportDtos.Figures;
import com.wiresales.report.SalesReportDtos.Period;
import java.util.List;
import java.util.UUID;

/** R20 Target attainment. Attainment values are ratios with 4 decimals ("0.8000" = 80%), null without a target. */
public final class TargetReportDtos {

	private TargetReportDtos() {
	}

	/** Summed monthly targets; a currency target is null when no month in the span has one. */
	public record TargetTotals(String tons, String valueUsd, String valueEur, String valueTry) {
	}

	public record CurrencyAttainment(Currency currency, String target, String actual, String attainment) {
	}

	/** Won and confirmed figures against the target of the same span. */
	public record Attainment(TargetTotals target, Figures won, Figures confirmed, String tonsAttainment,
			List<CurrencyAttainment> valueAttainment) {
	}

	/**
	 * Month-to-date run-rate of the current month: {@code projectedTons = actualTons / elapsedBusinessDays *
	 * businessDaysInMonth} (Monday to Friday, no holiday calendar).
	 */
	public record RunRate(int elapsedBusinessDays, int businessDaysInMonth, String actualTons, String projectedTons,
			String projectedAttainment) {
	}

	/** {@code ytd}: 1 January of the period end year up to the period end. {@code runRate}: null unless today is in the period. */
	public record TargetRow(UUID repId, String repName, boolean active, Attainment period, Attainment ytd,
			RunRate runRate) {
	}

	public record TargetAttainmentReport(Period period, TargetRow overall, List<TargetRow> reps) {
	}
}
