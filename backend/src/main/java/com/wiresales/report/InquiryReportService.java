package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.InquirySource;
import com.wiresales.report.InquiryReportDtos.InquiryResponseReport;
import com.wiresales.report.InquiryReportDtos.InquiryRow;
import com.wiresales.report.InquiryReportDtos.LeadSourceReport;
import com.wiresales.report.InquiryReportDtos.NotQuotedFigures;
import com.wiresales.report.InquiryReportDtos.NotQuotedGroup;
import com.wiresales.report.InquiryReportDtos.OpenDrafts;
import com.wiresales.report.InquiryReportDtos.ResponseBucket;
import com.wiresales.report.InquiryReportDtos.ResponseTime;
import com.wiresales.report.InquiryReportDtos.SourceBucket;
import com.wiresales.report.InquiryReportDtos.SourceRow;
import com.wiresales.report.InquiryReportDtos.TimeToQuoteWin;
import com.wiresales.report.InquiryReportRepository.DecidedBucketRow;
import com.wiresales.report.InquiryReportRepository.DraftAgeRow;
import com.wiresales.report.InquiryReportRepository.KeyRow;
import com.wiresales.report.InquiryReportRepository.ResponseData;
import com.wiresales.report.InquiryReportRepository.ResponseRow;
import com.wiresales.report.InquiryReportRepository.SourceCount;
import com.wiresales.report.InquiryReportRepository.SourceDecidedRow;
import com.wiresales.report.InquiryReportRepository.SourceWonRow;
import com.wiresales.report.ReportSupport.Acc;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportRepository.DecidedRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R18 Inquiry response (period on inquiryReceivedAt; a rep sees own data, a manager all) and R19 Lead source
 * (manager only).
 */
@Service
public class InquiryReportService {

	static final Set<Granularity> R18_GRANULARITIES = Set.of(Granularity.WEEK, Granularity.MONTH);
	static final Set<Granularity> R19_GRANULARITIES = Set.of(Granularity.MONTH, Granularity.QUARTER, Granularity.YEAR);
	private static final List<String> TIME_BUCKETS = List.of("0-1", "2-3", "4+");

	private final InquiryReportRepository repository;
	private final ReportSupport support;

	public InquiryReportService(InquiryReportRepository repository, ReportSupport support) {
		this.repository = repository;
		this.support = support;
	}

	// ------------------------------------------------------------------------- R18

	@Transactional(readOnly = true)
	public InquiryResponseReport inquiryResponse(LocalDate from, LocalDate to, Granularity granularity, UUID repId) {
		ReportPeriod period = support.period(from, to, granularity, R18_GRANULARITIES, Granularity.MONTH);
		UUID scoped = support.ownerScope(repId);
		LocalDate f = period.from();
		LocalDate t = period.to();

		ResponseData data = repository.responseData(period.granularity(), f, t, scoped);
		List<ResponseRow> perRep = data.perRep();
		List<ResponseRow> bucketRows = data.buckets();
		List<DraftAgeRow> drafts = repository.openDrafts(support.today(), scoped);
		List<KeyRow> byReason = repository.notQuotedByReason(f, t, scoped);
		List<KeyRow> byCategory = repository.notQuotedByCategory(f, t, scoped);
		List<KeyRow> byCountry = repository.notQuotedByCountry(f, t, scoped);
		List<DecidedBucketRow> decided = data.decided();

		Set<UUID> withData = new HashSet<>();
		perRep.forEach(r -> withData.add(r.ownerId()));
		drafts.forEach(r -> withData.add(r.ownerId()));
		byReason.forEach(r -> withData.add(r.ownerId()));
		decided.forEach(r -> withData.add(r.ownerId()));

		List<InquiryRow> reps = support.repRows(scoped, withData).stream().map(u -> {
			UUID id = u.getId();
			return new InquiryRow(id, u.getFullName(), u.isActive(),
					responseTime(forOwner(perRep, ResponseRow::ownerId, id).stream().findFirst().orElse(null)),
					openDrafts(forOwner(drafts, DraftAgeRow::ownerId, id)),
					notQuoted(forOwner(byReason, KeyRow::ownerId, id), forOwner(byCategory, KeyRow::ownerId, id),
							forOwner(byCountry, KeyRow::ownerId, id)),
					timeToQuoteWin(forOwner(decided, DecidedBucketRow::ownerId, id)));
		}).toList();
		InquiryRow overall = new InquiryRow(null, null, true, responseTime(data.overall()),
				openDrafts(drafts), notQuoted(byReason, byCategory, byCountry), timeToQuoteWin(decided));
		Map<LocalDate, ResponseRow> byBucket = new TreeMap<>();
		bucketRows.forEach(r -> byBucket.put(r.bucket(), r));
		List<ResponseBucket> buckets = period.bucketStarts().stream()
				.map(b -> new ResponseBucket(b, responseTime(byBucket.get(b)))).toList();
		return new InquiryResponseReport(new Period(f, t, period.granularity()), overall, reps, buckets);
	}

	private static <T> List<T> forOwner(List<T> rows, Function<T, UUID> owner, UUID id) {
		return rows.stream().filter(r -> Objects.equals(owner.apply(r), id)).toList();
	}

	private static ResponseTime responseTime(ResponseRow r) {
		if (r == null || r.n() == 0) {
			return new ResponseTime(null, 0, null, null);
		}
		return new ResponseTime(ReportSupport.one(r.median()), (int) r.n(), ReportSupport.ratio(r.within1(), r.n()),
				ReportSupport.ratio(r.within2(), r.n()));
	}

	private static OpenDrafts openDrafts(List<DraftAgeRow> rows) {
		return new OpenDrafts((int) rows.stream().mapToLong(DraftAgeRow::days0to1).sum(),
				(int) rows.stream().mapToLong(DraftAgeRow::days2to3).sum(),
				(int) rows.stream().mapToLong(DraftAgeRow::days4plus).sum());
	}

	private static NotQuotedFigures notQuoted(List<KeyRow> reason, List<KeyRow> category, List<KeyRow> country) {
		Acc total = new Acc();
		reason.forEach(r -> total.add(r.count(), r.tons(), r.incomplete(), null, BigDecimal.ZERO));
		return new NotQuotedFigures((int) total.count, ReportSupport.tons(total.tons, total.incomplete), groups(reason),
				groups(category), groups(country));
	}

	private static List<NotQuotedGroup> groups(List<KeyRow> rows) {
		Map<String, Acc> byKey = new TreeMap<>();
		rows.forEach(r -> byKey.computeIfAbsent(r.key() == null ? "" : r.key(), k -> new Acc()).add(r.count(), r.tons(),
				r.incomplete(), null, BigDecimal.ZERO));
		return byKey.entrySet().stream().map(e -> new NotQuotedGroup(e.getKey(), (int) e.getValue().count,
				ReportSupport.tons(e.getValue().tons, e.getValue().incomplete))).toList();
	}

	private static List<TimeToQuoteWin> timeToQuoteWin(List<DecidedBucketRow> rows) {
		List<TimeToQuoteWin> list = new ArrayList<>();
		for (String bucket : TIME_BUCKETS) {
			long won = 0;
			long all = 0;
			for (DecidedBucketRow r : rows) {
				if (r.bucket().equals(bucket)) {
					won += r.won();
					all += r.won() + r.lost() + r.expired();
				}
			}
			list.add(new TimeToQuoteWin(bucket, (int) all, (int) won,
					all >= ReportSupport.MIN_DECIDED ? ReportSupport.ratio(won, all) : null));
		}
		return list;
	}

	// ------------------------------------------------------------------------- R19

	private record SourceKey(String source, String detail) {
	}

	private static final class SourceAcc {
		long newLeads;
		long converted;
		long sent;
		final Acc won = new Acc();
		final List<DecidedRow> decided = new ArrayList<>();
	}

	/** Manager only (403 for a rep). Per source and detail over the period; buckets are totals over all sources. */
	@Transactional(readOnly = true)
	public LeadSourceReport leadSource(LocalDate from, LocalDate to, Granularity granularity) {
		support.requireManager();
		ReportPeriod period = support.period(from, to, granularity, R19_GRANULARITIES, Granularity.MONTH);
		Granularity g = period.granularity();
		LocalDate f = period.from();
		LocalDate t = period.to();

		Map<SourceKey, SourceAcc> acc = new TreeMap<>(Comparator
				.comparing((SourceKey k) -> k.source() == null ? "~" : k.source())
				.thenComparing(k -> k.detail() == null ? "" : k.detail()));
		Map<LocalDate, long[]> buckets = new TreeMap<>();
		period.bucketStarts().forEach(b -> buckets.put(b, new long[4]));

		for (SourceCount c : repository.newLeads(g, f, t)) {
			get(acc, c.source(), c.detail()).newLeads += c.count();
			bucket(buckets, c.bucket())[0] += c.count();
		}
		for (SourceCount c : repository.convertedLeads(g, f, t)) {
			get(acc, c.source(), c.detail()).converted += c.count();
			bucket(buckets, c.bucket())[1] += c.count();
		}
		for (SourceCount c : repository.quotesSent(g, f, t)) {
			get(acc, c.source(), c.detail()).sent += c.count();
			bucket(buckets, c.bucket())[2] += c.count();
		}
		for (SourceWonRow w : repository.won(g, f, t)) {
			get(acc, w.source(), w.detail()).won.add(w.count(), w.tons(), w.incomplete(), w.currency(), w.value());
			bucket(buckets, w.bucket())[3] += w.count();
		}
		for (SourceDecidedRow d : repository.decided(g, f, t)) {
			get(acc, d.source(), d.detail()).decided.add(new DecidedRow(d.bucket(), null, d.won(), d.lost(), d.expired(),
					BigDecimal.ZERO, BigDecimal.ZERO));
		}

		List<SourceRow> rows = acc.entrySet().stream().map(e -> {
			SourceAcc a = e.getValue();
			SalesReportDtos.WinRates rates = ReportSupport.winRates(a.decided, null);
			return new SourceRow(e.getKey().source() == null ? null : InquirySource.valueOf(e.getKey().source()),
					e.getKey().detail(), (int) a.newLeads, (int) a.converted, (int) a.sent, a.won.figures(), rates.decided(),
					rates.winRate());
		}).toList();
		List<SourceBucket> bucketList = buckets.entrySet().stream().map(e -> new SourceBucket(e.getKey(),
				(int) e.getValue()[0], (int) e.getValue()[1], (int) e.getValue()[2], (int) e.getValue()[3])).toList();
		return new LeadSourceReport(new Period(f, t, g), rows, bucketList);
	}

	private static SourceAcc get(Map<SourceKey, SourceAcc> acc, String source, String detail) {
		return acc.computeIfAbsent(new SourceKey(source, detail), k -> new SourceAcc());
	}

	private static long[] bucket(Map<LocalDate, long[]> buckets, LocalDate b) {
		return buckets.computeIfAbsent(b, k -> new long[4]);
	}
}
