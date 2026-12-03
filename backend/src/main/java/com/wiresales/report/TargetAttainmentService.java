package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.report.ReportSupport.Acc;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportRepository.Metric;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.TargetReportDtos.Attainment;
import com.wiresales.report.TargetReportDtos.CurrencyAttainment;
import com.wiresales.report.TargetReportDtos.RunRate;
import com.wiresales.report.TargetReportDtos.TargetAttainmentReport;
import com.wiresales.report.TargetReportDtos.TargetRow;
import com.wiresales.report.TargetReportDtos.TargetTotals;
import com.wiresales.target.SalesTarget;
import com.wiresales.target.SalesTargetRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R20 Target attainment per rep: won tons and value per currency against the monthly targets that start inside the
 * period (a target is not pro-rated for a period that starts mid-month), confirmed tons, year to date and, when today
 * is in the period, the run-rate of the current month. A rep sees only the own row. Attainment is never computed
 * across currencies: value attainment is per currency.
 */
@Service
public class TargetAttainmentService {

	static final Set<Granularity> GRANULARITIES = Set.of(Granularity.MONTH, Granularity.QUARTER, Granularity.YEAR);

	private final SalesReportRepository repository;
	private final SalesTargetRepository targets;
	private final ReportSupport support;

	public TargetAttainmentService(SalesReportRepository repository, SalesTargetRepository targets,
			ReportSupport support) {
		this.repository = repository;
		this.targets = targets;
		this.support = support;
	}

	@Transactional(readOnly = true)
	public TargetAttainmentReport targetAttainment(LocalDate from, LocalDate to, Granularity granularity, UUID repId) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.MONTH);
		UUID scoped = support.ownerScope(repId);
		ReportFilter f = ReportFilter.owner(scoped);
		LocalDate pf = period.from();
		LocalDate pt = period.to();
		LocalDate today = support.today();
		LocalDate ytdFrom = LocalDate.of(pt.getYear(), 1, 1);

		Map<UUID, List<MetricRow>> won = ReportSupport.byOwner(repository.metric(Metric.WON, null, pf, pt, f), MetricRow::ownerId);
		Map<UUID, List<MetricRow>> confirmed = ReportSupport
				.byOwner(repository.metric(Metric.WON_CONFIRMED, null, pf, pt, f), MetricRow::ownerId);
		Map<UUID, List<MetricRow>> ytdWon = ReportSupport.byOwner(repository.metric(Metric.WON, null, ytdFrom, pt, f),
				MetricRow::ownerId);
		Map<UUID, List<MetricRow>> ytdConfirmed = ReportSupport
				.byOwner(repository.metric(Metric.WON_CONFIRMED, null, ytdFrom, pt, f), MetricRow::ownerId);

		List<SalesTarget> ytdTargets = targets.findByMonthBetween(ytdFrom, pt).stream()
				.filter(t -> scoped == null || t.getRepId().equals(scoped)).toList();
		LocalDate firstMonth = pf.withDayOfMonth(1);
		// The period may start in an earlier year than its end year; targets outside the YTD span still count for it.
		List<SalesTarget> periodTargets = (firstMonth.isBefore(ytdFrom) ? targets.findByMonthBetween(firstMonth, pt) : ytdTargets)
				.stream().filter(t -> !t.getMonth().isBefore(firstMonth))
				.filter(t -> scoped == null || t.getRepId().equals(scoped)).toList();

		boolean current = !today.isBefore(pf) && !today.isAfter(pt);
		LocalDate monthStart = today.withDayOfMonth(1);
		Map<UUID, List<MetricRow>> mtd = current
				? ReportSupport.byOwner(repository.metric(Metric.WON, null, monthStart, today, f), MetricRow::ownerId)
				: Map.of();
		List<SalesTarget> thisMonth = current
				? ytdTargets.stream().filter(t -> t.getMonth().equals(monthStart)).toList()
				: List.of();

		Set<UUID> withData = new HashSet<>(won.keySet());
		periodTargets.forEach(t -> withData.add(t.getRepId()));
		ytdTargets.forEach(t -> withData.add(t.getRepId()));
		ytdWon.keySet().forEach(withData::add);

		List<TargetRow> reps = support.repRows(scoped, withData).stream().map(u -> {
			UUID id = u.getId();
			return row(id, u.getFullName(), u.isActive(), won.getOrDefault(id, List.of()),
					confirmed.getOrDefault(id, List.of()), only(periodTargets, id), ytdWon.getOrDefault(id, List.of()),
					ytdConfirmed.getOrDefault(id, List.of()), only(ytdTargets, id), current, today,
					mtd.getOrDefault(id, List.of()), only(thisMonth, id));
		}).toList();
		TargetRow overall = row(null, null, true, flat(won), flat(confirmed), periodTargets, flat(ytdWon),
				flat(ytdConfirmed), ytdTargets, current, today, flat(mtd), thisMonth);
		return new TargetAttainmentReport(new Period(pf, pt, period.granularity()), overall, reps);
	}

	private static List<SalesTarget> only(List<SalesTarget> all, UUID repId) {
		return all.stream().filter(t -> t.getRepId().equals(repId)).toList();
	}

	private static List<MetricRow> flat(Map<UUID, List<MetricRow>> byOwner) {
		return byOwner.values().stream().flatMap(List::stream).toList();
	}

	private static TargetRow row(UUID repId, String name, boolean active, List<MetricRow> won, List<MetricRow> confirmed,
			List<SalesTarget> periodTargets, List<MetricRow> ytdWon, List<MetricRow> ytdConfirmed,
			List<SalesTarget> ytdTargets, boolean current, LocalDate today, List<MetricRow> mtd,
			List<SalesTarget> monthTargets) {
		RunRate runRate = current ? runRate(today, mtd, monthTargets) : null;
		return new TargetRow(repId, name, active, attainment(won, confirmed, periodTargets),
				attainment(ytdWon, ytdConfirmed, ytdTargets), runRate);
	}

	static Attainment attainment(List<MetricRow> won, List<MetricRow> confirmed, List<SalesTarget> ts) {
		Acc wonAcc = new Acc();
		won.forEach(wonAcc::add);
		TargetTotals totals = ts.isEmpty() ? null : totals(ts);
		String tonsAttainment = null;
		List<CurrencyAttainment> values = new ArrayList<>();
		if (totals != null) {
			BigDecimal targetTons = sum(ts, SalesTarget::getTons);
			tonsAttainment = ratio(wonAcc.tons, targetTons);
			for (Currency c : Currency.values()) {
				BigDecimal target = sumOrNull(ts, valueOf(c));
				if (target != null) {
					BigDecimal actual = wonAcc.value.getOrDefault(c.name(), BigDecimal.ZERO);
					values.add(new CurrencyAttainment(c, target.setScale(2, RoundingMode.HALF_UP).toPlainString(),
							actual.setScale(2, RoundingMode.HALF_UP).toPlainString(), ratio(actual, target)));
				}
			}
		}
		return new Attainment(totals, wonAcc.figures(), ReportSupport.figures(confirmed), tonsAttainment, values);
	}

	private static Function<SalesTarget, BigDecimal> valueOf(Currency c) {
		return switch (c) {
			case USD -> SalesTarget::getValueUsd;
			case EUR -> SalesTarget::getValueEur;
			case TRY -> SalesTarget::getValueTry;
		};
	}

	private static TargetTotals totals(List<SalesTarget> ts) {
		return new TargetTotals(sum(ts, SalesTarget::getTons).setScale(3, RoundingMode.HALF_UP).toPlainString(),
				money(sumOrNull(ts, SalesTarget::getValueUsd)), money(sumOrNull(ts, SalesTarget::getValueEur)),
				money(sumOrNull(ts, SalesTarget::getValueTry)));
	}

	private static String money(BigDecimal v) {
		return v == null ? null : v.setScale(2, RoundingMode.HALF_UP).toPlainString();
	}

	private static BigDecimal sum(List<SalesTarget> ts, Function<SalesTarget, BigDecimal> f) {
		return ts.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private static BigDecimal sumOrNull(List<SalesTarget> ts, Function<SalesTarget, BigDecimal> f) {
		List<BigDecimal> present = ts.stream().map(f).filter(v -> v != null).toList();
		return present.isEmpty() ? null : present.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	/** actual / target with 4 decimals, null when the target is zero. */
	private static String ratio(BigDecimal actual, BigDecimal target) {
		return target.signum() == 0 ? null : actual.divide(target, 4, RoundingMode.HALF_UP).toPlainString();
	}

	private static RunRate runRate(LocalDate today, List<MetricRow> mtd, List<SalesTarget> monthTargets) {
		LocalDate start = today.withDayOfMonth(1);
		int elapsed = businessDays(start, today);
		int total = businessDays(start, start.withDayOfMonth(start.lengthOfMonth()));
		if (elapsed == 0) {
			return null;
		}
		Acc acc = new Acc();
		mtd.forEach(acc::add);
		BigDecimal projected = acc.tons.multiply(BigDecimal.valueOf(total)).divide(BigDecimal.valueOf(elapsed), 3,
				RoundingMode.HALF_UP);
		String attainment = null;
		if (!monthTargets.isEmpty()) {
			attainment = ratio(projected, sum(monthTargets, SalesTarget::getTons));
		}
		return new RunRate(elapsed, total, acc.tons.setScale(3, RoundingMode.HALF_UP).toPlainString(),
				projected.toPlainString(), attainment);
	}

	/** Weekdays from {@code from} to {@code to}, both inclusive. */
	static int businessDays(LocalDate from, LocalDate to) {
		int n = 0;
		for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
			if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
				n++;
			}
		}
		return n;
	}
}
