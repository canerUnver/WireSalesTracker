package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.FollowUpChannel;
import com.wiresales.report.SalesReportDtos.BucketCount;
import com.wiresales.report.SalesReportDtos.BusinessDays;
import com.wiresales.report.SalesReportDtos.ExpiredWithoutContact;
import com.wiresales.report.SalesReportDtos.FollowUpReport;
import com.wiresales.report.SalesReportDtos.FollowUpRow;
import com.wiresales.report.SalesReportDtos.FollowUpsLogged;
import com.wiresales.report.SalesReportDtos.Overdue;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportRepository.ChannelRow;
import com.wiresales.report.SalesReportRepository.DecidedFollowUpRow;
import com.wiresales.report.SalesReportRepository.ExpiredContactRow;
import com.wiresales.report.SalesReportRepository.MedianRow;
import com.wiresales.report.SalesReportRepository.OverdueRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R5 Follow-up discipline, one row per rep. Business days are Monday to Friday; Turkish holidays come later. */
@Service
public class FollowUpReportService {

	static final Set<Granularity> GRANULARITIES = Set.of(Granularity.DAY, Granularity.WEEK, Granularity.MONTH);

	private final SalesReportRepository repository;
	private final ReportSupport support;

	public FollowUpReportService(SalesReportRepository repository, ReportSupport support) {
		this.repository = repository;
		this.support = support;
	}

	@Transactional(readOnly = true)
	public FollowUpReport followUp(LocalDate from, LocalDate to, Granularity granularity, UUID repId) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.DAY);
		UUID scoped = support.ownerScope(repId);
		LocalDate today = support.today();

		Map<UUID, OverdueRow> overdue = index(repository.overdue(today, scoped), OverdueRow::ownerId);
		Map<UUID, List<ChannelRow>> logged = ReportSupport
				.byOwner(repository.followUps(period.granularity(), period.from(), period.to(), scoped), ChannelRow::userId);
		Map<UUID, MedianRow> firstFollowUp = index(
				repository.firstFollowUpBusinessDays(period.from(), period.to(), scoped), MedianRow::ownerId);
		Map<UUID, ExpiredContactRow> expired = index(
				repository.expiredWithoutContact(period.from(), period.to(), scoped), ExpiredContactRow::ownerId);
		Map<UUID, DecidedFollowUpRow> decided = index(
				repository.decidedFollowUps(period.from(), period.to(), scoped), DecidedFollowUpRow::ownerId);

		Set<UUID> withData = new HashSet<>();
		withData.addAll(overdue.keySet());
		withData.addAll(logged.keySet());
		withData.addAll(firstFollowUp.keySet());
		withData.addAll(expired.keySet());
		withData.addAll(decided.keySet());

		List<FollowUpRow> rows = support.repRows(scoped, withData).stream().map(u -> {
			UUID id = u.getId();
			OverdueRow o = overdue.get(id);
			MedianRow m = firstFollowUp.get(id);
			ExpiredContactRow e = expired.get(id);
			DecidedFollowUpRow d = decided.get(id);
			int expiredCount = e == null ? 0 : (int) e.expired();
			int withoutContact = e == null ? 0 : (int) e.withoutContact();
			int decidedCount = d == null ? 0 : (int) d.decided();
			return new FollowUpRow(id, u.getFullName(), u.isActive(),
					new Overdue(o == null ? 0 : (int) o.count(),
							o == null || o.medianDays() == null ? null : ReportSupport.one(o.medianDays())),
					logged(period, logged.getOrDefault(id, List.of())),
					new BusinessDays(m == null || m.median() == null ? null : ReportSupport.one(m.median()),
							m == null ? 0 : (int) m.n()),
					new ExpiredWithoutContact(withoutContact, expiredCount,
							expiredCount == 0 ? null : percent(withoutContact, expiredCount),
							expiredCount == 0 ? null : ratio(withoutContact, expiredCount)),
					decidedCount,
					decidedCount == 0 ? null : BigDecimal.valueOf(d.followUps())
							.divide(BigDecimal.valueOf(decidedCount), 2, RoundingMode.HALF_UP).toPlainString());
		}).toList();

		return new FollowUpReport(new Period(period.from(), period.to(), period.granularity()), today, rows);
	}

	private static FollowUpsLogged logged(ReportPeriod period, List<ChannelRow> rows) {
		Map<FollowUpChannel, Integer> byChannel = new EnumMap<>(FollowUpChannel.class);
		for (FollowUpChannel c : FollowUpChannel.values()) {
			byChannel.put(c, 0);
		}
		Map<LocalDate, Integer> byBucket = new HashMap<>();
		int total = 0;
		for (ChannelRow r : rows) {
			byChannel.merge(FollowUpChannel.valueOf(r.channel()), (int) r.count(), Integer::sum);
			byBucket.merge(r.bucket(), (int) r.count(), Integer::sum);
			total += (int) r.count();
		}
		List<BucketCount> buckets = period.bucketStarts().stream()
				.map(b -> new BucketCount(b, byBucket.getOrDefault(b, 0))).toList();
		return new FollowUpsLogged(total, byChannel, buckets);
	}

	private static String ratio(long part, long whole) {
		return BigDecimal.valueOf(part).divide(BigDecimal.valueOf(whole), 4, RoundingMode.HALF_UP).toPlainString();
	}

	private static String percent(long part, long whole) {
		return BigDecimal.valueOf(part * 100).divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP).toPlainString();
	}

	private static <T> Map<UUID, T> index(List<T> rows, java.util.function.Function<T, UUID> key) {
		Map<UUID, T> map = new HashMap<>();
		rows.forEach(r -> map.put(key.apply(r), r));
		return map;
	}
}
