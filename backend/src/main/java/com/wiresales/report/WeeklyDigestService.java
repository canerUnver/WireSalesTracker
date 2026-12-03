package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.quote.QuoteSettings;
import com.wiresales.report.DigestDtos.Audience;
import com.wiresales.report.DigestDtos.OpenDeal;
import com.wiresales.report.DigestDtos.OverdueRep;
import com.wiresales.report.DigestDtos.PendingApproval;
import com.wiresales.report.DigestDtos.WeekFigures;
import com.wiresales.report.DigestDtos.WeeklyDigest;
import com.wiresales.report.DigestRepository.DealRow;
import com.wiresales.report.ReportSupport.Acc;
import com.wiresales.report.SalesReportDtos.AwaitingItem;
import com.wiresales.report.SalesReportDtos.Figures;
import com.wiresales.report.SalesReportRepository.Metric;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.SalesReportRepository.OverdueRow;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R38 Weekly digest. Assumptions: {@code weekStart} is moved back to its Monday; the default is the last completed ISO
 * week; "same week last year" is the week 52 weeks earlier; "expiring this week" looks 7 days ahead from today (the
 * digest is read on Monday for the week that just ended); late reorders are the LATE and SEASONAL_LATE customers of R30.
 * The digest is a plain response; sending it by push or email is out of scope.
 */
@Service
public class WeeklyDigestService {

	static final int TOP_DEALS = 5;
	/** Rows per list in the digest; the full size is in the matching count field. */
	static final int LIST_CAP = 10;

	private final SalesReportRepository repository;
	private final DigestRepository digest;
	private final ReorderRadarService radar;
	private final QuoteSettings quoteSettings;
	private final ReportSupport support;

	public WeeklyDigestService(SalesReportRepository repository, DigestRepository digest, ReorderRadarService radar,
			QuoteSettings quoteSettings, ReportSupport support) {
		this.repository = repository;
		this.digest = digest;
		this.radar = radar;
		this.quoteSettings = quoteSettings;
		this.support = support;
	}

	@Transactional(readOnly = true)
	public WeeklyDigest weeklyDigest(LocalDate weekStartParam) {
		LocalDate today = support.today();
		UUID scoped = support.ownerScope(null);
		boolean manager = scoped == null;
		LocalDate weekStart = weekStartParam == null
				? today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1)
				: weekStartParam.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
		ReportFilter f = ReportFilter.owner(scoped);

		List<OpenDeal> expiring = digest.expiring(scoped, today, today.plusDays(6)).stream().map(WeeklyDigestService::deal).toList();
		List<AwaitingItem> awaiting = OrderReportService.awaitingItems(
				repository.awaitingConfirmation(LocalDate.of(2000, 1, 1), today, f), today,
				quoteSettings.orderConfirmationAlertDays(), quoteSettings.autoCloseDays(), quoteSettings.autoCloseStartDate());
		List<OverdueRep> overdue = overdue(today, scoped);
		var late = radar.late(scoped);

		if (!manager) {
			return new WeeklyDigest(weekStart, weekStart.plusDays(6), Audience.REP, null, null, null, null, cap(expiring),
					cap(overdue), null, cap(awaiting), cap(late), null, expiring.size(), overdue.size(), awaiting.size(),
					late.size(), null);
		}
		Acc pipeline = new Acc();
		digest.openPipeline().forEach(p -> pipeline.add(p.count(), p.tons(), p.incomplete(), p.currency(), p.value()));
		List<OpenDeal> top = digest.topByTons(null, TOP_DEALS).stream().map(WeeklyDigestService::deal).toList();
		List<PendingApproval> approvals = digest.pendingApprovals().stream().map(a -> new PendingApproval(a.id(),
				a.quoteId(), a.quoteNo(), a.ownerId(), a.rep(), a.requestedAt(), a.reason())).toList();
		return new WeeklyDigest(weekStart, weekStart.plusDays(6), Audience.MANAGER, week(weekStart, f),
				week(weekStart.minusWeeks(1), f), week(weekStart.minusWeeks(52), f), pipeline.figures(), cap(expiring),
				cap(overdue), top, cap(awaiting), cap(late), cap(approvals), expiring.size(), overdue.size(), awaiting.size(),
				late.size(), approvals.size());
	}

	/** The first {@value #LIST_CAP} rows of a list; the full size travels in the {@code ...Count} field. */
	private static <T> List<T> cap(List<T> list) {
		return list.size() <= LIST_CAP ? list : List.copyOf(list.subList(0, LIST_CAP));
	}

	private WeekFigures week(LocalDate start, ReportFilter f) {
		LocalDate end = start.plusDays(6);
		List<MetricRow> missed = repository.metric(Metric.MISSED, null, start, end, f).stream()
				.filter(r -> !r.requoted()).toList();
		return new WeekFigures(start, ReportSupport.figures(repository.metric(Metric.SENT, null, start, end, f)),
				ReportSupport.figures(repository.metric(Metric.WON, null, start, end, f)), ReportSupport.figures(missed));
	}

	private List<OverdueRep> overdue(LocalDate today, UUID scoped) {
		List<OverdueRow> rows = repository.overdue(today, scoped);
		Set<UUID> ids = new HashSet<>();
		rows.forEach(r -> ids.add(r.ownerId()));
		return support.repRows(scoped, ids).stream().map(u -> rows.stream().filter(r -> r.ownerId().equals(u.getId()))
				.findFirst().map(r -> new OverdueRep(u.getId(), u.getFullName(), (int) r.count(),
						r.medianDays() == null ? null : ReportSupport.one(r.medianDays())))
				.orElse(null)).filter(o -> o != null).toList();
	}

	private static OpenDeal deal(DealRow d) {
		return new OpenDeal(d.id(), d.quoteNo(), QuoteStatus.valueOf(d.status()), d.customer(), d.country(), d.ownerId(),
				d.rep(), d.validUntil(), WonReportService.str(d.tons(), 3), d.tonsIncomplete(),
				WonReportService.str(d.value(), 2), d.currency() == null ? null : Currency.valueOf(d.currency()));
	}
}
