package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.report.ReportSupport.Acc;
import com.wiresales.report.SalesReportDtos.CountryFigures;
import com.wiresales.report.SalesReportDtos.Page;
import com.wiresales.report.SalesReportDtos.PartialShortfall;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportDtos.WonItem;
import com.wiresales.report.SalesReportDtos.WonReport;
import com.wiresales.report.SalesReportDtos.WonSummary;
import com.wiresales.report.SalesReportRepository.CountryRow;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.SalesReportRepository.PartialRow;
import com.wiresales.report.SalesReportRepository.WonListRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R3 Won sales, by wonAt. */
@Service
public class WonReportService {

	static final int CSV_MAX_ROWS = 100_000;
	static final Set<String> SORT_KEYS = Set.of("date", "customer", "rep", "tons", "value", "incoterm");
	static final Set<Granularity> GRANULARITIES = Set.of(Granularity.DAY, Granularity.WEEK, Granularity.MONTH, Granularity.YEAR);

	private final SalesReportRepository repository;
	private final ReportSupport support;

	public WonReportService(SalesReportRepository repository, ReportSupport support) {
		this.repository = repository;
		this.support = support;
	}

	@Transactional(readOnly = true)
	public WonReport won(LocalDate from, LocalDate to, Granularity granularity, UUID repId, String country,
			ProductCategory category, Currency currency, Incoterm incoterm, boolean partialOnly, String sort, String dir, int page, int size) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.DAY);
		ReportSupport.checkPage(page);
		ReportSupport.checkPageSize(size);
		ReportSort order = ReportSort.parse(sort, dir, SORT_KEYS);
		ReportFilter f = new ReportFilter(support.ownerScope(repId), ReportQueryService.normalizeCountry(country),
				category, currency, incoterm, partialOnly, null, null, null);

		List<MetricRow> rows = repository.metric(SalesReportRepository.Metric.WON, period.granularity(), period.from(),
				period.to(), f);

		Acc shortfall = new Acc();
		int partialCount = 0;
		for (PartialRow p : repository.partialWins(period.from(), period.to(), f)) {
			partialCount += (int) p.count();
			shortfall.add(0, p.shortfallTons(), p.tonsIncomplete(), p.currency(), p.shortfallValue());
		}
		PartialShortfall partialShortfall = new PartialShortfall(ReportSupport.tons(shortfall.tons, shortfall.incomplete),
				ReportSupport.money(shortfall.value));
		WonSummary summary = new WonSummary(ReportSupport.figures(rows), partialCount, partialShortfall,
				ReportSupport.figures(repository.metric(SalesReportRepository.Metric.WON_CONFIRMED, null, period.from(),
						period.to(), f)),
				ReportSupport.figures(repository.metric(SalesReportRepository.Metric.WON_CANCELLED, null, period.from(),
						period.to(), f)),
				ReportSupport.figures(repository.metric(SalesReportRepository.Metric.WON_AUTO_CLOSED, null, period.from(),
						period.to(), f)));

		Map<String, Acc> byCountry = new TreeMap<>();
		for (CountryRow c : repository.wonByCountry(period.from(), period.to(), f)) {
			byCountry.computeIfAbsent(c.country(), k -> new Acc()).add(c.count(), c.tons(), c.incomplete(), c.currency(),
					c.value());
		}
		List<CountryFigures> countries = byCountry.entrySet().stream()
				.map(e -> new CountryFigures(e.getKey(), e.getValue().figures())).toList();

		List<WonItem> items = repository.wonList(period.from(), period.to(), f, order, page, size).stream()
				.map(WonReportService::item).toList();
		long total = repository.countWon(period.from(), period.to(), f);

		return new WonReport(new Period(period.from(), period.to(), period.granularity()), summary,
				ReportSupport.buckets(period, rows), countries,
				ReportSupport.pricePerTon(repository.pricePerTon(period.from(), period.to(), f)),
				new Page<>(items, page, size, total));
	}

	/** All rows of the R3 list for the CSV export (same period, filters and scope; capped at 100000 rows). */
	@Transactional(readOnly = true)
	public List<WonItem> wonRows(LocalDate from, LocalDate to, Granularity granularity, UUID repId, String country,
			ProductCategory category, Currency currency, Incoterm incoterm, boolean partialOnly, String sort, String dir) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.DAY);
		ReportSort order = ReportSort.parse(sort, dir, SORT_KEYS);
		ReportFilter f = new ReportFilter(support.ownerScope(repId), ReportQueryService.normalizeCountry(country),
				category, currency, incoterm, partialOnly, null, null, null);
		return repository.wonList(period.from(), period.to(), f, order, 0, CSV_MAX_ROWS).stream().map(WonReportService::item).toList();
	}

	private static WonItem item(WonListRow r) {
		return new WonItem(r.id(), r.quoteNo(), r.customerId(), r.customer(), r.country(), r.ownerId(), r.rep(), r.wonAt(),
				str(r.wonTons(), 3), r.wonTonsIncomplete(), str(r.wonValue(), 2),
				r.currency() == null ? null : Currency.valueOf(r.currency()),
				r.incoterm() == null ? null : Incoterm.valueOf(r.incoterm()), r.namedPlace(), r.advancePercent(),
				r.balanceMethod(), r.paymentNote(), r.leadTimeMin(), r.leadTimeMax(), r.orderReference(), r.partial());
	}

	static String str(BigDecimal v, int scale) {
		return v == null ? null : v.setScale(scale, RoundingMode.HALF_UP).toPlainString();
	}
}
