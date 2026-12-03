package com.wiresales.report;

import com.wiresales.common.ApiException;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.report.ReorderRadarDtos.RadarItem;
import com.wiresales.report.ReorderRadarDtos.RadarStatus;
import com.wiresales.report.ReorderRadarDtos.ReorderRadarReport;
import com.wiresales.report.ReorderRadarDtos.RepeatRate;
import com.wiresales.report.ReorderRadarRepository.CategoryTons;
import com.wiresales.report.ReorderRadarRepository.QuoteActivity;
import com.wiresales.report.ReorderRadarRepository.WinRow;
import com.wiresales.setting.SettingService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Collator;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R30 Reorder radar (snapshot, scoped by customer owner). Assumptions: every non-cancelled WON quote is one win (two
 * wins on one day give a gap of 0); the median gap uses all wins ever, the win/tons figures the trailing 12 months;
 * DORMANT is checked before the other statuses; an open quote is a DRAFT, SENT or NEGOTIATING quote; "seasonal" means
 * segment FENCE_INSTALLER or more than half of all won tons in WELDED_FENCE_ROLL / WELDED_MESH_PANEL.
 */
@Service
public class ReorderRadarService {

	private static final Set<String> SEASONAL_CATEGORIES = Set.of("WELDED_FENCE_ROLL", "WELDED_MESH_PANEL");
	private static final int MIN_WINS = 3;

	private final ReorderRadarRepository repository;
	private final ReportSupport support;
	private final SettingService settings;

	public ReorderRadarService(ReorderRadarRepository repository, ReportSupport support, SettingService settings) {
		this.repository = repository;
		this.support = support;
		this.settings = settings;
	}

	int dormantDays() {
		return settings.getInt("reorder.dormantDays", 90);
	}

	/** Sort keys of the radar list; without a sort the default order is status, then days late, then customer. */
	static final Set<String> SORT_KEYS = Set.of("expectedNextOrder", "lastWonAt", "wonTons12m", "customer");

	/**
	 * Filter by {@code status} (null = all), sort by one of {@link #SORT_KEYS} ({@code dir} asc/desc, rows without a value
	 * last, ties by customer name in Turkish order and id) and page. {@code size} null = no paging (CSV export).
	 */
	@Transactional(readOnly = true)
	public ReorderRadarReport radar(UUID repId, String country, String segment, ProductCategory category,
			RadarStatus status, String sort, String dir, int page, Integer size) {
		Comparator<RadarItem> order = order(sort, dir);
		ReorderRadarReport all = radar(repId, country, segment, category);
		List<RadarItem> filtered = new ArrayList<>(all.items().stream().filter(i -> status == null || i.status() == status).toList());
		if (order != null) {
			filtered.sort(order);
		}
		int pageNo = Math.max(0, page);
		int pageSize = size == null ? Math.max(1, filtered.size()) : size;
		int from = size == null ? 0 : (int) Math.min((long) pageNo * pageSize, filtered.size());
		List<RadarItem> slice = filtered.subList(from, Math.min(filtered.size(), from + pageSize));
		return new ReorderRadarReport(all.asOf(), all.dormantDays(), all.repeatRate(), all.counts(), slice,
				size == null ? 0 : pageNo, pageSize, filtered.size());
	}

	private static Comparator<RadarItem> order(String sort, String dir) {
		boolean desc = false;
		if (dir != null && !dir.isBlank()) {
			desc = switch (dir.trim().toLowerCase(Locale.ROOT)) {
				case "asc" -> false;
				case "desc" -> true;
				default -> throw ApiException.validation("dir", "Geçersiz sıralama yönü; asc veya desc olmalıdır.");
			};
		}
		if (sort == null || sort.isBlank()) {
			if (dir != null && !dir.isBlank()) {
				throw ApiException.validation("sort", "Yön için bir sıralama alanı gerekir. İzin verilenler: "
						+ SORT_KEYS.stream().sorted().toList());
			}
			return null;
		}
		String key = sort.trim();
		if (!SORT_KEYS.contains(key)) {
			throw ApiException.validation("sort", "Geçersiz sıralama alanı. İzin verilenler: " + SORT_KEYS.stream().sorted().toList());
		}
		Collator tr = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
		Comparator<RadarItem> byCustomer = (a, b) -> tr.compare(a.customer(), b.customer());
		@SuppressWarnings({ "rawtypes", "unchecked" })
		Comparator<RadarItem> primary = switch (key) {
			case "expectedNextOrder" -> keyed(RadarItem::expectedNextOrder, Comparator.<LocalDate>naturalOrder(), desc);
			case "lastWonAt" -> keyed(RadarItem::lastWonAt, Comparator.<LocalDate>naturalOrder(), desc);
			case "wonTons12m" -> keyed(i -> new BigDecimal(i.wonTonsLast12Months()), Comparator.<BigDecimal>naturalOrder(), desc);
			default -> desc ? byCustomer.reversed() : byCustomer;
		};
		return primary.thenComparing(byCustomer).thenComparing(RadarItem::customerId);
	}

	/** Compares by a key, rows without a key last in both directions. */
	private static <K> Comparator<RadarItem> keyed(java.util.function.Function<RadarItem, K> key, Comparator<K> natural,
			boolean desc) {
		return Comparator.comparing(key, Comparator.nullsLast(desc ? natural.reversed() : natural));
	}

	@Transactional(readOnly = true)
	public ReorderRadarReport radar(UUID repId, String country, String segment, ProductCategory category) {
		UUID scoped = support.ownerScope(repId);
		String c = country == null || country.isBlank() ? null : country.trim().toUpperCase(Locale.ROOT);
		String seg = segment == null || segment.isBlank() ? null : segment.trim().toUpperCase(Locale.ROOT);
		List<RadarItem> items = build(scoped, c, seg, category == null ? null : category.name());
		int withWin = 0;
		int repeat = 0;
		for (RadarItem i : items) {
			if (i.winsLast12Months() >= 1) {
				withWin++;
			}
			if (i.winsLast12Months() >= 2) {
				repeat++;
			}
		}
		Map<RadarStatus, Integer> counts = new EnumMap<>(RadarStatus.class);
		for (RadarStatus s : RadarStatus.values()) {
			counts.put(s, 0);
		}
		items.forEach(i -> counts.merge(i.status(), 1, Integer::sum));
		RepeatRate rate = new RepeatRate(withWin, repeat, withWin == 0 ? null : ReportSupport.ratio(repeat, withWin));
		return new ReorderRadarReport(support.today(), dormantDays(), rate, counts, items, 0, items.size(), items.size());
	}

	/** LATE and SEASONAL_LATE customers in scope (used by the weekly digest). */
	@Transactional(readOnly = true)
	public List<RadarItem> late(UUID scopedOwner) {
		return build(scopedOwner, null, null, null).stream()
				.filter(i -> i.status() == RadarStatus.LATE || i.status() == RadarStatus.SEASONAL_LATE).toList();
	}

	private List<RadarItem> build(UUID ownerId, String country, String segment, String category) {
		LocalDate today = support.today();
		LocalDate since = today.minusMonths(12);
		int dormant = dormantDays();
		Map<UUID, List<WinRow>> wins = new LinkedHashMap<>();
		repository.wins(ownerId, country, segment, category)
				.forEach(w -> wins.computeIfAbsent(w.customerId(), k -> new ArrayList<>()).add(w));
		Map<UUID, Map<String, BigDecimal>> byCategory = new LinkedHashMap<>();
		for (CategoryTons t : repository.categoryTons(ownerId, country, segment, category)) {
			byCategory.computeIfAbsent(t.customerId(), k -> new LinkedHashMap<>()).put(t.category(), t.tons());
		}
		Map<UUID, QuoteActivity> activity = repository.activity().stream()
				.collect(Collectors.toMap(QuoteActivity::customerId, a -> a));

		List<RadarItem> items = new ArrayList<>();
		for (List<WinRow> list : wins.values()) {
			list.sort(Comparator.comparing(WinRow::wonAt));
			WinRow first = list.get(0);
			LocalDate last = list.get(list.size() - 1).wonAt();
			List<WinRow> recent = list.stream().filter(w -> !w.wonAt().isBefore(since)).toList();
			BigDecimal tons12 = recent.stream().map(WinRow::tons).reduce(BigDecimal.ZERO, BigDecimal::add);
			QuoteActivity act = activity.get(first.customerId());
			boolean open = act != null && act.open();
			LocalDate lastQuote = act == null ? null : act.lastQuoteAt();

			BigDecimal median = list.size() >= MIN_WINS ? median(list) : null;
			LocalDate expected = median == null ? null
					: last.plusDays(median.setScale(0, RoundingMode.HALF_UP).longValue());
			Integer daysLate = expected == null ? null : (int) Math.max(0, ChronoUnit.DAYS.between(expected, today));

			boolean contractor = "CONTRACTOR_PROJECT".equals(first.segment());
			boolean seasonal = "FENCE_INSTALLER".equals(first.segment())
					|| seasonalShare(byCategory.getOrDefault(first.customerId(), Map.of()));
			RadarStatus status;
			if (lastQuote == null || lastQuote.isBefore(today.minusDays(dormant))) {
				status = RadarStatus.DORMANT;
			}
			else if (seasonal) {
				status = seasonalLate(list, today, open) ? RadarStatus.SEASONAL_LATE
						: (list.size() < MIN_WINS ? RadarStatus.IRREGULAR : RadarStatus.ON_TRACK);
			}
			else if (median == null) {
				status = RadarStatus.IRREGULAR;
			}
			else if (!open && !contractor && BigDecimal.valueOf(ChronoUnit.DAYS.between(last, today))
					.compareTo(median.multiply(new BigDecimal("1.2"))) > 0) {
				status = RadarStatus.LATE;
			}
			else {
				status = RadarStatus.ON_TRACK;
			}
			items.add(new RadarItem(first.customerId(), first.customer(), first.country(), first.segment(),
					first.ownerId(), first.rep(), recent.size(), tons12.setScale(3, RoundingMode.HALF_UP).toPlainString(),
					list.size(), last, median == null ? null : ReportSupport.one(median), expected, daysLate, open,
					lastQuote, status));
		}
		items.sort(Comparator.comparingInt((RadarItem i) -> i.status().ordinal())
				.thenComparing(i -> i.daysLate() == null ? 0 : -i.daysLate()).thenComparing(RadarItem::customer).thenComparing(RadarItem::customerId));
		return items;
	}

	/** A win in [today-1y-30d, today-1y+30d], none in the past 30 days this year, and no open quote. */
	private static boolean seasonalLate(List<WinRow> wins, LocalDate today, boolean open) {
		if (open) {
			return false;
		}
		LocalDate ly = today.minusYears(1);
		boolean lastYear = wins.stream()
				.anyMatch(w -> !w.wonAt().isBefore(ly.minusDays(30)) && !w.wonAt().isAfter(ly.plusDays(30)));
		boolean thisYear = wins.stream()
				.anyMatch(w -> !w.wonAt().isBefore(today.minusDays(30)) && !w.wonAt().isAfter(today));
		return lastYear && !thisYear;
	}

	private static boolean seasonalShare(Map<String, BigDecimal> tons) {
		BigDecimal all = tons.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
		if (all.signum() == 0) {
			return false;
		}
		BigDecimal seasonal = tons.entrySet().stream().filter(e -> SEASONAL_CATEGORIES.contains(e.getKey()))
				.map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add);
		return seasonal.multiply(BigDecimal.valueOf(2)).compareTo(all) > 0;
	}

	private static BigDecimal median(List<WinRow> sorted) {
		List<Long> gaps = new ArrayList<>();
		for (int i = 1; i < sorted.size(); i++) {
			gaps.add(ChronoUnit.DAYS.between(sorted.get(i - 1).wonAt(), sorted.get(i).wonAt()));
		}
		gaps.sort(Long::compare);
		int n = gaps.size();
		return n % 2 == 1 ? BigDecimal.valueOf(gaps.get(n / 2))
				: BigDecimal.valueOf(gaps.get(n / 2 - 1) + gaps.get(n / 2)).divide(BigDecimal.valueOf(2), 1,
						RoundingMode.HALF_UP);
	}
}
