package com.wiresales.report;

import com.wiresales.report.SalesReportDtos.MissedFigures;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportDtos.RepBucket;
import com.wiresales.report.SalesReportDtos.RepMetrics;
import com.wiresales.report.SalesReportDtos.RepPerformanceReport;
import com.wiresales.report.SalesReportDtos.RepRow;
import com.wiresales.report.SalesReportDtos.WinRates;
import com.wiresales.report.SalesReportRepository.ChannelRow;
import com.wiresales.report.SalesReportRepository.DecidedRow;
import com.wiresales.report.SalesReportRepository.MedianRow;
import com.wiresales.report.SalesReportRepository.Metric;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.SalesReportRepository.PriceRow;
import com.wiresales.user.AppUser;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R1 Rep performance: one row per rep (a rep only gets their own row, no team totals or ranking). Quotes sent by
 * sentAt, follow-ups by activity date, won by wonAt, missed by missedAt. Win rates and median days to win appear only
 * in the overall figures and in MONTH / YEAR buckets (too noisy per week).
 */
@Service
public class RepPerformanceReportService {

	static final Set<Granularity> GRANULARITIES = Set.of(Granularity.WEEK, Granularity.MONTH, Granularity.YEAR);

	private final SalesReportRepository repository;
	private final ReportSupport support;

	public RepPerformanceReportService(SalesReportRepository repository, ReportSupport support) {
		this.repository = repository;
		this.support = support;
	}

	@Transactional(readOnly = true)
	public RepPerformanceReport repPerformance(LocalDate from, LocalDate to, Granularity granularity, UUID repId) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.MONTH);
		UUID scoped = support.ownerScope(repId);
		ReportFilter f = ReportFilter.owner(scoped);
		Granularity g = period.granularity();
		boolean ratesPerBucket = g == Granularity.MONTH || g == Granularity.YEAR;

		Map<UUID, List<MetricRow>> sent = ReportSupport
				.byOwner(repository.metric(Metric.SENT, g, period.from(), period.to(), f), MetricRow::ownerId);
		Map<UUID, List<MetricRow>> won = ReportSupport
				.byOwner(repository.metric(Metric.WON, g, period.from(), period.to(), f), MetricRow::ownerId);
		Map<UUID, List<MetricRow>> missed = ReportSupport
				.byOwner(repository.metric(Metric.MISSED, g, period.from(), period.to(), f), MetricRow::ownerId);
		Map<UUID, List<ChannelRow>> followUps = ReportSupport
				.byOwner(repository.followUps(g, period.from(), period.to(), scoped), ChannelRow::userId);
		Map<UUID, List<DecidedRow>> decidedOverall = ReportSupport
				.byOwner(repository.decided(null, period.from(), period.to(), f), DecidedRow::ownerId);
		Map<UUID, List<DecidedRow>> decidedBuckets = ratesPerBucket ? ReportSupport
				.byOwner(repository.decided(g, period.from(), period.to(), f), DecidedRow::ownerId) : Map.of();
		Map<UUID, List<MedianRow>> medianOverall = ReportSupport
				.byOwner(repository.medianDaysToWin(null, period.from(), period.to(), f), MedianRow::ownerId);
		Map<UUID, List<MedianRow>> medianBuckets = ratesPerBucket ? ReportSupport
				.byOwner(repository.medianDaysToWin(g, period.from(), period.to(), f), MedianRow::ownerId) : Map.of();
		Map<UUID, List<PriceRow>> prices = ReportSupport
				.byOwner(repository.pricePerTon(period.from(), period.to(), f), PriceRow::ownerId);

		Set<UUID> withData = new HashSet<>();
		withData.addAll(sent.keySet());
		withData.addAll(won.keySet());
		withData.addAll(missed.keySet());
		withData.addAll(followUps.keySet());

		List<RepRow> rows = support.repRows(scoped, withData).stream().map(u -> {
			UUID id = u.getId();
			List<MetricRow> s = sent.getOrDefault(id, List.of());
			List<MetricRow> w = won.getOrDefault(id, List.of());
			List<MetricRow> m = missed.getOrDefault(id, List.of());
			List<ChannelRow> fu = followUps.getOrDefault(id, List.of());

			WinRates overallRates = ReportSupport.winRates(decidedOverall.getOrDefault(id, List.of()),
					medianOverall.getOrDefault(id, List.of()).stream().findFirst().orElse(null));
			RepMetrics overall = metrics(s, fu, w, m, overallRates);

			List<RepBucket> buckets = period.bucketStarts().stream().map(b -> {
				WinRates rates = null;
				if (ratesPerBucket) {
					rates = ReportSupport.winRates(
							decidedBuckets.getOrDefault(id, List.of()).stream().filter(d -> b.equals(d.bucket())).toList(),
							medianBuckets.getOrDefault(id, List.of()).stream().filter(d -> b.equals(d.bucket())).findFirst()
									.orElse(null));
				}
				return new RepBucket(b, metrics(in(s, b), fu.stream().filter(c -> b.equals(c.bucket())).toList(),
						in(w, b), in(m, b), rates));
			}).toList();

			return repRow(u, overall, buckets, ReportSupport.pricePerTon(prices.getOrDefault(id, List.of())));
		}).toList();

		return new RepPerformanceReport(new Period(period.from(), period.to(), g), rows);
	}

	private static RepRow repRow(AppUser u, RepMetrics overall, List<RepBucket> buckets,
			List<SalesReportDtos.PricePerTon> price) {
		return new RepRow(u.getId(), u.getFullName(), u.isActive(), overall, buckets, price);
	}

	private static List<MetricRow> in(List<MetricRow> rows, LocalDate bucket) {
		return rows.stream().filter(r -> Objects.equals(bucket, r.bucket())).toList();
	}

	private static RepMetrics metrics(List<MetricRow> sent, List<ChannelRow> followUps, List<MetricRow> won,
			List<MetricRow> missed, WinRates rates) {
		List<MetricRow> counted = missed.stream().filter(r -> !r.requoted()).toList();
		int requoted = (int) missed.stream().filter(MetricRow::requoted).mapToLong(MetricRow::count).sum();
		MissedFigures missedFigures = new MissedFigures(ReportSupport.figures(counted),
				ReportSupport.figures(counted.stream().filter(r -> r.status().equals("LOST")).toList()),
				ReportSupport.figures(counted.stream().filter(r -> r.status().equals("EXPIRED")).toList()), requoted);
		return new RepMetrics(ReportSupport.figures(sent), (int) followUps.stream().mapToLong(ChannelRow::count).sum(),
				ReportSupport.figures(won), missedFigures, rates);
	}
}
