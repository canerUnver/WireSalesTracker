package com.wiresales.report;

import com.wiresales.report.ChartReportDtos.MissedSegment;
import com.wiresales.report.ChartReportDtos.MonthTons;
import com.wiresales.report.ChartReportDtos.MonthlyTonsReport;
import com.wiresales.report.ChartReportDtos.QuotedOutcomeReport;
import com.wiresales.report.ChartReportDtos.QuotedSegment;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportDtos.Tons;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.SalesReportRepository.OutcomeRow;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The two chart reports of the web redesign: tons per month (BE-15) and where the quoted tons went (BE-16). */
@Service
public class ChartReportService {

	private static final Set<Granularity> MONTH_ONLY = Set.of(Granularity.MONTH);

	private final SalesReportRepository repository;
	private final ReportSupport support;

	public ChartReportService(SalesReportRepository repository, ReportSupport support) {
		this.repository = repository;
		this.support = support;
	}

	/**
	 * BE-15: every month of the range, won tons (R3, by wonAt) and missed tons (R4, by missedAt, re-quoted quotes
	 * excluded) side by side; months without data are zero. Filters repId (a rep may only send their own id), country,
	 * category.
	 */
	@Transactional(readOnly = true)
	public MonthlyTonsReport monthlyTons(LocalDate from, LocalDate to, UUID repId, String country, ProductCategory category) {
		ReportPeriod period = support.period(from, to, Granularity.MONTH, MONTH_ONLY, Granularity.MONTH);
		ReportFilter f = new ReportFilter(support.ownerScope(repId), ReportQueryService.normalizeCountry(country), category,
				null, null, false, null, null, null);
		List<MetricRow> won = repository.metric(SalesReportRepository.Metric.WON, Granularity.MONTH, period.from(), period.to(), f);
		List<MetricRow> missed = repository.metric(SalesReportRepository.Metric.MISSED, Granularity.MONTH, period.from(),
				period.to(), f).stream().filter(r -> !r.requoted()).toList();
		List<MonthTons> months = period.bucketStarts().stream()
				.map(m -> new MonthTons(m, sum(won, m), sum(missed, m))).toList();
		return new MonthlyTonsReport(new Period(period.from(), period.to(), Granularity.MONTH), months);
	}

	private static Tons sum(List<MetricRow> rows, LocalDate bucket) {
		BigDecimal tons = BigDecimal.ZERO;
		long incomplete = 0;
		for (MetricRow r : rows) {
			if (bucket.equals(r.bucket())) {
				tons = tons.add(r.tons());
				incomplete += r.incomplete();
			}
		}
		return ReportSupport.tons(tons, incomplete);
	}

	/**
	 * BE-16 (decisions Q88): quotes sent in the period, split by what became of them. Won = the won part of WON
	 * quotes; missed = LOST + EXPIRED quotes plus the unwon part of partial wins (shown separately inside missed); open =
	 * SENT + NEGOTIATING; other = any other status (none today). Assumption: a chain of revisions or re-quotes counts
	 * once, at its latest quote (superseded revisions are not in the cohort and a re-quoted quote is left out).
	 */
	@Transactional(readOnly = true)
	public QuotedOutcomeReport quotedOutcome(LocalDate from, LocalDate to, UUID repId) {
		ReportPeriod period = support.period(from, to, Granularity.MONTH, MONTH_ONLY, Granularity.MONTH);
		ReportFilter f = ReportFilter.owner(support.ownerScope(repId));
		Map<String, OutcomeRow> byStatus = new HashMap<>();
		repository.quotedOutcome(period.from(), period.to(), f).forEach(r -> byStatus.put(r.status(), r));

		long count = 0;
		BigDecimal quotedTons = BigDecimal.ZERO;
		long quotedIncomplete = 0;
		Acc won = new Acc();
		Acc shortfall = new Acc();
		Acc missed = new Acc();
		Acc open = new Acc();
		Acc other = new Acc();
		for (OutcomeRow r : byStatus.values()) {
			count += r.count();
			quotedTons = quotedTons.add(r.tons());
			quotedIncomplete += r.incomplete();
			switch (r.status()) {
				case "WON" -> {
					won.add(r.wonTons(), r.wonIncomplete());
					shortfall.add(r.shortfallTons(), r.shortfallIncomplete());
				}
				case "LOST", "EXPIRED" -> missed.add(r.tons(), r.incomplete());
				case "SENT", "NEGOTIATING" -> open.add(r.tons(), r.incomplete());
				default -> other.add(r.tons(), r.incomplete());
			}
		}
		missed.add(shortfall.tons, shortfall.incomplete);
		return new QuotedOutcomeReport(new Period(period.from(), period.to(), null),
				new QuotedSegment((int) count, ReportSupport.tons(quotedTons, 0).tons(), (int) quotedIncomplete),
				won.tons(), new MissedSegment(missed.tons().tons(), missed.incomplete, shortfall.tons()), open.tons(),
				other.tons());
	}

	private static final class Acc {
		BigDecimal tons = BigDecimal.ZERO;
		int incomplete;

		void add(BigDecimal t, long inc) {
			tons = tons.add(t);
			incomplete += (int) inc;
		}

		Tons tons() {
			return ReportSupport.tons(tons, incomplete);
		}
	}
}
