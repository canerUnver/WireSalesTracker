package com.wiresales.report;

import com.wiresales.common.ApiException;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.report.ReportSupport.Acc;
import com.wiresales.report.SalesReportDtos.FilterRep;
import com.wiresales.report.SalesReportDtos.MissedBucket;
import com.wiresales.report.SalesReportDtos.MissedCurrency;
import com.wiresales.report.SalesReportDtos.MissedFilterOptions;
import com.wiresales.report.SalesReportDtos.MissedItem;
import com.wiresales.report.SalesReportDtos.MissedReport;
import com.wiresales.report.SalesReportDtos.MissedSummary;
import com.wiresales.report.SalesReportDtos.Page;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportDtos.ReasonFigures;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.SalesReportRepository.MissedListRow;
import com.wiresales.report.SalesReportRepository.ReasonRow;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R4 Missed sales (LOST + EXPIRED), by missedAt. Re-quoted quotes are left out of the totals and counted apart. */
@Service
public class MissedReportService {

	static final Set<String> SORT_KEYS = Set.of("date", "customer", "rep", "status", "reason", "competitor", "tons", "value");
	static final Set<Granularity> GRANULARITIES = Set.of(Granularity.DAY, Granularity.WEEK, Granularity.MONTH, Granularity.YEAR);

	private final SalesReportRepository repository;
	private final ReportSupport support;

	public MissedReportService(SalesReportRepository repository, ReportSupport support) {
		this.repository = repository;
		this.support = support;
	}

	@Transactional(readOnly = true)
	public MissedReport missed(LocalDate from, LocalDate to, Granularity granularity, UUID repId, QuoteStatus status,
			LostReason reason, CompetitorOrigin competitor, String country, ProductCategory category, Currency currency,
			String sort, String dir, int page, int size) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.DAY);
		ReportSupport.checkPage(page);
		ReportSupport.checkPageSize(size);
		ReportSort order = ReportSort.parse(sort, dir, SORT_KEYS);
		if (status != null && status != QuoteStatus.LOST && status != QuoteStatus.EXPIRED) {
			throw ApiException.validation("status", "Geçersiz durum; LOST veya EXPIRED olmalıdır.");
		}
		ReportFilter f = new ReportFilter(support.ownerScope(repId), ReportQueryService.normalizeCountry(country),
				category, currency, null, false, status, reason, competitor);

		List<MetricRow> all = repository.metric(SalesReportRepository.Metric.MISSED, period.granularity(), period.from(),
				period.to(), f);
		int requoted = 0;
		int ourSide = 0;
		List<MetricRow> counted = new ArrayList<>();
		for (MetricRow r : all) {
			if (r.requoted()) {
				requoted += (int) r.count();
				continue;
			}
			counted.add(r);
			if (r.ourSide()) {
				ourSide += (int) r.count();
			}
		}
		List<MetricRow> lost = counted.stream().filter(r -> r.status().equals("LOST")).toList();
		List<MetricRow> expired = counted.stream().filter(r -> r.status().equals("EXPIRED")).toList();
		Acc expiredAcc = new Acc();
		expired.forEach(expiredAcc::add);

		MissedSummary summary = new MissedSummary(ReportSupport.figures(counted), ReportSupport.figures(lost),
				expiredAcc.figures(), requoted, ourSide, (int) expiredAcc.count,
				(int) repository.recoverable(support.today(), f),
				(int) repository.missedWithoutFollowUp(period.from(), period.to(), f), byCurrency(counted));

		// Counts per bucket in one pass each (a stream over all rows per bucket was 2 x buckets x rows).
		Map<LocalDate, Long> lostByBucket = countByBucket(lost);
		Map<LocalDate, Long> expiredByBucket = countByBucket(expired);
		List<MissedBucket> buckets = ReportSupport.buckets(period, counted).stream()
				.map(b -> new MissedBucket(b.bucketStart(), b.figures(), lostByBucket.getOrDefault(b.bucketStart(), 0L).intValue(),
						expiredByBucket.getOrDefault(b.bucketStart(), 0L).intValue()))
				.toList();

		List<ReasonFigures> reasons = repository.missedReasons(period.from(), period.to(), f).stream()
				.sorted(Comparator.comparingLong(ReasonRow::count).reversed().thenComparing(ReasonRow::reason))
				.map(r -> new ReasonFigures(r.reason(), isOurSide(r.reason()), (int) r.count(),
						ReportSupport.tons(r.tons(), r.incomplete())))
				.toList();

		List<MissedItem> items = repository.missedList(period.from(), period.to(), f, order, page, size).stream()
				.map(MissedReportService::item).toList();
		long total = repository.countMissed(period.from(), period.to(), f);

		// Drop-down options: rep scope only (a rep sees only own quotes), not the other filters.
		SalesReportRepository.MissedOptions o = repository.missedOptions(period.from(), period.to(),
				ReportFilter.owner(support.ownerScope(null)));
		MissedFilterOptions options = new MissedFilterOptions(o.reasons(), o.competitorOrigins(), o.countries(),
				o.reps().stream().map(r -> new FilterRep(r.repId(), r.repName())).toList());

		return new MissedReport(new Period(period.from(), period.to(), period.granularity()), summary, buckets, reasons,
				options, new Page<>(items, page, size, total));
	}

	/** Count, tons and value per currency of the counted (not re-quoted) missed quotes; currencies are never summed. */
	private static List<MissedCurrency> byCurrency(List<MetricRow> counted) {
		Map<String, Acc> byCurrency = new TreeMap<>();
		for (MetricRow r : counted) {
			if (r.currency() != null) {
				byCurrency.computeIfAbsent(r.currency(), k -> new Acc()).add(r);
			}
		}
		return byCurrency.entrySet().stream().map(e -> {
			Acc a = e.getValue();
			return new MissedCurrency(Currency.valueOf(e.getKey()), (int) a.count, ReportSupport.tons(a.tons, a.incomplete).tons(),
					(int) a.incomplete, WonReportService.str(a.value.get(e.getKey()), 2));
		}).toList();
	}

	private static Map<LocalDate, Long> countByBucket(List<MetricRow> rows) {
		Map<LocalDate, Long> map = new HashMap<>();
		rows.forEach(r -> map.merge(r.bucket(), r.count(), Long::sum));
		return map;
	}

	private static boolean isOurSide(String reason) {
		return reason.equals(LostReason.PRICE_WITHDRAWN_OUR_SIDE.name())
				|| reason.equals(LostReason.CAPACITY_DECLINED.name());
	}

	/** All rows of the R4 list for the CSV export (same period, filters and scope; capped at 100000 rows). */
	@Transactional(readOnly = true)
	public List<MissedItem> missedRows(LocalDate from, LocalDate to, Granularity granularity, UUID repId,
			QuoteStatus status, LostReason reason, CompetitorOrigin competitor, String country, ProductCategory category,
			Currency currency, String sort, String dir) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.DAY);
		ReportSort order = ReportSort.parse(sort, dir, SORT_KEYS);
		if (status != null && status != QuoteStatus.LOST && status != QuoteStatus.EXPIRED) {
			throw ApiException.validation("status", "Geçersiz durum; LOST veya EXPIRED olmalıdır.");
		}
		ReportFilter f = new ReportFilter(support.ownerScope(repId), ReportQueryService.normalizeCountry(country),
				category, currency, null, false, status, reason, competitor);
		return repository.missedList(period.from(), period.to(), f, order, 0, WonReportService.CSV_MAX_ROWS).stream()
				.map(MissedReportService::item).toList();
	}

	private static MissedItem item(MissedListRow r) {
		return new MissedItem(r.id(), r.quoteNo(), r.customerId(), r.customer(), r.country(), r.ownerId(), r.rep(), r.missedAt(),
				QuoteStatus.valueOf(r.status()), r.reason(), r.ourSide(), r.requoted(), r.competitorOrigin(),
				WonReportService.str(r.competitorPrice(), 2), WonReportService.str(r.tons(), 3), r.tonsIncomplete(),
				WonReportService.str(r.value(), 2), r.currency() == null ? null : Currency.valueOf(r.currency()));
	}
}
