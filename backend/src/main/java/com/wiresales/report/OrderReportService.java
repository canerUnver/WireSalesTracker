package com.wiresales.report;

import com.wiresales.common.ApiException;
import com.wiresales.quote.QuoteEnums.BalanceMethod;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteOrderRules;
import com.wiresales.quote.QuoteSettings;
import com.wiresales.report.SalesReportDtos.AwaitingItem;
import com.wiresales.report.SalesReportDtos.CancelledReason;
import com.wiresales.report.SalesReportDtos.Figures;
import com.wiresales.report.SalesReportDtos.OrderBucket;
import com.wiresales.report.SalesReportDtos.OrderConfirmationReport;
import com.wiresales.report.SalesReportDtos.OrderRow;
import com.wiresales.report.SalesReportDtos.Period;
import com.wiresales.report.SalesReportRepository.AwaitingRow;
import com.wiresales.report.SalesReportRepository.CancelledRow;
import com.wiresales.report.SalesReportRepository.MedianRow;
import com.wiresales.report.SalesReportRepository.Metric;
import com.wiresales.report.SalesReportRepository.MetricRow;
import java.math.BigDecimal;
import java.text.Collator;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R23 Order confirmation, by wonAt: wins, confirmed orders and their share, the median days from win to confirmation,
 * the awaiting list with age and cancelled orders by reason. A rep sees own data only; a manager all reps.
 */
@Service
public class OrderReportService {

	static final Set<Granularity> GRANULARITIES = Set.of(Granularity.WEEK, Granularity.MONTH);

	private final SalesReportRepository repository;
	private final ReportSupport support;
	private final QuoteSettings quoteSettings;

	public OrderReportService(SalesReportRepository repository, ReportSupport support, QuoteSettings quoteSettings) {
		this.repository = repository;
		this.support = support;
		this.quoteSettings = quoteSettings;
	}

	@Transactional(readOnly = true)
	public OrderConfirmationReport orderConfirmation(LocalDate from, LocalDate to, Granularity granularity, UUID repId,
			String sort, String dir, int page, Integer size) {
		ReportPeriod period = support.period(from, to, granularity, GRANULARITIES, Granularity.MONTH);
		UUID scoped = support.ownerScope(repId);
		ReportFilter f = ReportFilter.owner(scoped);
		Granularity g = period.granularity();
		LocalDate pf = period.from();
		LocalDate pt = period.to();

		Map<UUID, List<MetricRow>> won = ReportSupport.byOwner(repository.metric(Metric.WON, g, pf, pt, f), MetricRow::ownerId);
		Map<UUID, List<MetricRow>> confirmed = ReportSupport
				.byOwner(repository.metric(Metric.WON_CONFIRMED, g, pf, pt, f), MetricRow::ownerId);
		Map<UUID, List<MetricRow>> cancelled = ReportSupport
				.byOwner(repository.metric(Metric.WON_CANCELLED, g, pf, pt, f), MetricRow::ownerId);
		Map<UUID, List<MedianRow>> median = ReportSupport.byOwner(repository.medianDaysToConfirm(true, pf, pt, f),
				MedianRow::ownerId);
		MedianRow overallMedian = repository.medianDaysToConfirm(false, pf, pt, f).stream().findFirst().orElse(null);
		Map<UUID, List<CancelledRow>> reasons = ReportSupport.byOwner(repository.cancelledByReason(pf, pt, f),
				CancelledRow::ownerId);

		Set<UUID> withData = new HashSet<>(won.keySet());
		List<AwaitingRow> awaitingRows = repository.awaitingConfirmation(pf, pt, f);
		awaitingRows.forEach(a -> withData.add(a.ownerId()));

		List<OrderRow> reps = support.repRows(scoped, withData).stream().map(u -> {
			UUID id = u.getId();
			return row(period, id, u.getFullName(), u.isActive(), won.getOrDefault(id, List.of()),
					confirmed.getOrDefault(id, List.of()), cancelled.getOrDefault(id, List.of()),
					median.getOrDefault(id, List.of()).stream().findFirst().orElse(null),
					reasons.getOrDefault(id, List.of()));
		}).toList();
		OrderRow overall = row(period, null, null, true, flat(won), flat(confirmed), flat(cancelled), overallMedian,
				flatReasons(reasons));

		LocalDate today = support.today();
		int alertDays = quoteSettings.orderConfirmationAlertDays();
		List<AwaitingItem> awaiting = new ArrayList<>(awaitingItems(awaitingRows, today, alertDays, quoteSettings.autoCloseDays(),
				quoteSettings.autoCloseStartDate()));
		awaiting.sort(awaitingOrder(sort, dir));
		int pageNo = Math.max(0, page);
		int pageSize = size == null ? Math.max(1, awaiting.size()) : size;
		int start = size == null ? 0 : (int) Math.min((long) pageNo * pageSize, awaiting.size());
		List<AwaitingItem> slice = awaiting.subList(start, Math.min(awaiting.size(), start + pageSize));
		return new OrderConfirmationReport(new Period(pf, pt, g), overall, reps, slice, size == null ? 0 : pageNo,
				pageSize, awaiting.size());
	}

	/** Sort keys of the awaiting list (default: oldest win first, as before). Money is sorted by currency, then amount. */
	static final Set<String> AWAITING_SORT_KEYS = Set.of("wonAt", "days", "customer", "rep", "missing", "tons", "value",
			"piNo");

	/**
	 * Order of the awaiting list: key (rows without a value last), then oldest win, quote number and id (a unique
	 * tie-breaker). Text sorts use Turkish collation. Unknown key or direction is a 400.
	 */
	static Comparator<AwaitingItem> awaitingOrder(String sort, String dir) {
		boolean desc = false;
		if (dir != null && !dir.isBlank()) {
			desc = switch (dir.trim().toLowerCase(Locale.ROOT)) {
				case "asc" -> false;
				case "desc" -> true;
				default -> throw ApiException.validation("dir", "Geçersiz sıralama yönü; asc veya desc olmalıdır.");
			};
		}
		String key = sort == null || sort.isBlank() ? "wonAt" : sort.trim();
		if (!AWAITING_SORT_KEYS.contains(key)) {
			throw ApiException.validation("sort",
					"Geçersiz sıralama alanı. İzin verilenler: " + AWAITING_SORT_KEYS.stream().sorted().toList());
		}
		Collator tr = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
		Comparator<String> text = tr::compare;
		Comparator<AwaitingItem> tail = Comparator.comparing(AwaitingItem::wonAt).thenComparing(AwaitingItem::quoteNo)
				.thenComparing(AwaitingItem::quoteId);
		Comparator<AwaitingItem> primary = switch (key) {
			case "customer" -> keyed(AwaitingItem::customer, text, desc);
			case "rep" -> keyed(AwaitingItem::rep, text, desc);
			case "piNo" -> keyed(AwaitingItem::piNo, text, desc);
			case "tons" -> keyed(i -> i.wonTons() == null ? null : new BigDecimal(i.wonTons()), Comparator.<BigDecimal>naturalOrder(), desc);
			case "value" -> keyed(i -> i.currency() == null || i.wonValue() == null ? null
					: i.currency().name() + String.format("%020d", new BigDecimal(i.wonValue()).movePointRight(2).longValue()),
					Comparator.<String>naturalOrder(), desc);
			case "missing" -> keyed(i -> i.missing().size() + String.join(",", i.missing()), Comparator.<String>naturalOrder(), desc);
			case "days" -> keyed(AwaitingItem::daysSinceWon, Comparator.<Integer>naturalOrder(), desc);
			default -> keyed(AwaitingItem::wonAt, Comparator.<LocalDate>naturalOrder(), desc);
		};
		return primary.thenComparing(tail);
	}

	private static <K> Comparator<AwaitingItem> keyed(java.util.function.Function<AwaitingItem, K> key,
			Comparator<K> natural, boolean desc) {
		return Comparator.comparing(key, Comparator.nullsLast(desc ? natural.reversed() : natural));
	}

	static List<AwaitingItem> awaitingItems(List<AwaitingRow> rows, LocalDate today, int alertDays, int autoCloseDays,
			LocalDate autoCloseStart) {
		return rows.stream().map(a -> {
			int days = (int) ChronoUnit.DAYS.between(a.wonAt(), today);
			LocalDate autoCloseOn = QuoteOrderRules.autoCloseOn(a.wonAt(), a.piDate(), a.orderRestoredAt(), a.advanceReceivedAt(),
					a.lcReceivedAt(), autoCloseDays, autoCloseStart);
			return new AwaitingItem(a.id(), a.quoteNo(), a.customer(), a.country(), a.ownerId(), a.rep(), a.wonAt(), days,
					days > alertDays, WonReportService.str(a.wonTons(), 3), a.wonTonsIncomplete(),
					WonReportService.str(a.wonValue(), 2), a.currency() == null ? null : Currency.valueOf(a.currency()),
					a.piNo(), QuoteOrderRules.advanceRequired(a.advancePercent()),
					QuoteOrderRules.lcRequired(a.balanceMethod() == null ? null : BalanceMethod.valueOf(a.balanceMethod())),
					QuoteOrderRules.missing(a.piDate(), a.advancePercent(),
							a.balanceMethod() == null ? null : BalanceMethod.valueOf(a.balanceMethod()), a.advanceReceivedAt(),
							a.lcReceivedAt()),
					autoCloseOn, QuoteOrderRules.closingSoon(autoCloseOn, today));
		}).toList();
	}

	private static OrderRow row(ReportPeriod period, UUID repId, String name, boolean active, List<MetricRow> won,
			List<MetricRow> confirmed, List<MetricRow> cancelled, MedianRow median, List<CancelledRow> reasons) {
		Figures wonFigures = ReportSupport.figures(won);
		Figures confirmedFigures = ReportSupport.figures(confirmed);
		String share = wonFigures.count() == 0 ? null
				: ReportSupport.ratio(confirmedFigures.count(), wonFigures.count());
		Map<String, ReportSupport.Acc> byReason = new TreeMap<>();
		reasons.forEach(r -> byReason.computeIfAbsent(r.reason() == null ? "" : r.reason(), k -> new ReportSupport.Acc())
				.add(r.count(), r.tons(), r.incomplete(), null, BigDecimal.ZERO));
		List<CancelledReason> cancelledReasons = byReason.entrySet().stream().map(e -> new CancelledReason(e.getKey(),
				(int) e.getValue().count, ReportSupport.tons(e.getValue().tons, e.getValue().incomplete))).toList();
		List<OrderBucket> buckets = period.bucketStarts().stream().map(b -> new OrderBucket(b,
				ReportSupport.figures(in(won, b)), ReportSupport.figures(in(confirmed, b)))).toList();
		return new OrderRow(repId, name, active, wonFigures, confirmedFigures, share,
				median == null || median.median() == null ? null : ReportSupport.one(median.median()),
				median == null ? 0 : (int) median.n(), ReportSupport.figures(cancelled), cancelledReasons, buckets);
	}

	private static List<MetricRow> in(List<MetricRow> rows, LocalDate bucket) {
		return rows.stream().filter(r -> Objects.equals(bucket, r.bucket())).toList();
	}

	private static List<MetricRow> flat(Map<UUID, List<MetricRow>> byOwner) {
		return byOwner.values().stream().flatMap(List::stream).toList();
	}

	private static List<CancelledRow> flatReasons(Map<UUID, List<CancelledRow>> byOwner) {
		return byOwner.values().stream().flatMap(List::stream).toList();
	}
}
