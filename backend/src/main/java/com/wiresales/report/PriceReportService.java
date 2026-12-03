package com.wiresales.report;

import com.wiresales.pricing.PricingSettings;
import com.wiresales.report.PriceReportDtos.BelowFloor;
import com.wiresales.report.PriceReportDtos.DisciplineFigures;
import com.wiresales.report.PriceReportDtos.KeyDiscipline;
import com.wiresales.report.PriceReportDtos.PriceDisciplineReport;
import com.wiresales.report.PriceReportDtos.PriceGroup;
import com.wiresales.report.PriceReportDtos.PriceMapBucket;
import com.wiresales.report.PriceReportDtos.PriceMapReport;
import com.wiresales.report.PriceReportDtos.PriceStats;
import com.wiresales.report.PriceReportDtos.RepDiscipline;
import com.wiresales.report.PriceReportDtos.WinRateSplit;
import com.wiresales.report.PriceReportRepository.DisciplineRow;
import com.wiresales.report.PriceReportRepository.PriceGroupRow;
import com.wiresales.report.SalesReportDtos.Period;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R21 Price discipline (manager only, MONTH, period on sentAt) and R22 Price map (MONTH or QUARTER; a rep sees own
 * lines plus the anonymised group median, a manager all lines). Assumption for R22: mesh and fence lines are grouped
 * by wire diameter band and coating like wire (aperture and panel size are not used).
 */
@Service
public class PriceReportService {

	static final Set<Granularity> R21_GRANULARITIES = Set.of(Granularity.MONTH);
	static final Set<Granularity> R22_GRANULARITIES = Set.of(Granularity.MONTH, Granularity.QUARTER);
	private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

	private final PriceReportRepository repository;
	private final ReportSupport support;
	private final PricingSettings pricing;

	public PriceReportService(PriceReportRepository repository, ReportSupport support, PricingSettings pricing) {
		this.repository = repository;
		this.support = support;
		this.pricing = pricing;
	}

	// ------------------------------------------------------------------------- R21

	@Transactional(readOnly = true)
	public PriceDisciplineReport priceDiscipline(LocalDate from, LocalDate to, Granularity granularity) {
		support.requireManager();
		ReportPeriod period = support.period(from, to, granularity, R21_GRANULARITIES, Granularity.MONTH);
		LocalDate pf = period.from();
		LocalDate pt = period.to();

		PriceReportRepository.DisciplineSets sets = repository.discipline(pf, pt);
		Map<String, DisciplineRow> byRep = byKey(sets.byRep());
		DisciplineRow all = sets.all();
		Set<UUID> withData = new HashSet<>();
		byRep.keySet().forEach(k -> withData.add(UUID.fromString(k)));
		List<RepDiscipline> reps = support.repRows(null, withData).stream()
				.map(u -> new RepDiscipline(u.getId(), u.getFullName(), u.isActive(),
						figures(byRep.get(u.getId().toString()))))
				.toList();
		List<KeyDiscipline> categories = keyed(sets.byCategory());
		List<KeyDiscipline> countries = keyed(sets.byCountry());
		return new PriceDisciplineReport(new Period(pf, pt, period.granularity()), figures(all), reps, categories, countries);
	}

	private static Map<String, DisciplineRow> byKey(List<DisciplineRow> rows) {
		Map<String, DisciplineRow> map = new LinkedHashMap<>();
		rows.forEach(r -> map.put(r.key(), r));
		return map;
	}

	private static List<KeyDiscipline> keyed(List<DisciplineRow> rows) {
		return rows.stream().sorted(Comparator.comparing(DisciplineRow::key))
				.map(r -> new KeyDiscipline(r.key(), figures(r))).toList();
	}

	private static DisciplineFigures figures(DisciplineRow r) {
		if (r == null) {
			return new DisciplineFigures(0, null, null, new BelowFloor(0, 0), split(0, 0), split(0, 0), 0);
		}
		return new DisciplineFigures((int) r.lines(), two(r.medianDiscount()), two(r.p80Discount()),
				new BelowFloor((int) r.belowApproved(), (int) r.belowNotRequired()),
				split(r.discountedDecided(), r.discountedWon()), split(r.plainDecided(), r.plainWon()),
				(int) r.priceListChanged());
	}

	private static WinRateSplit split(long decided, long won) {
		return new WinRateSplit((int) decided, (int) won,
				decided >= ReportSupport.MIN_DECIDED ? ReportSupport.ratio(won, decided) : null);
	}

	// ------------------------------------------------------------------------- R22

	@Transactional(readOnly = true)
	public PriceMapReport priceMap(LocalDate from, LocalDate to, Granularity granularity) {
		ReportPeriod period = support.period(from, to, granularity, R22_GRANULARITIES, Granularity.MONTH);
		UUID scoped = support.ownerScope(null);
		Granularity g = period.granularity();
		LocalDate pf = period.from();
		LocalDate pt = period.to();
		BigDecimal flagPct = pricing.spreadFlagPct();

		List<PriceGroupRow> quoted = repository.priceGroups(false, g, pf, pt, scoped);
		List<PriceGroupRow> won = repository.priceGroups(true, g, pf, pt, scoped);
		Map<String, PriceGroupRow> quotedByKey = new TreeMap<>();
		Map<String, PriceGroupRow> wonByKey = new TreeMap<>();
		quoted.forEach(r -> quotedByKey.put(key(r), r));
		won.forEach(r -> wonByKey.put(key(r), r));
		// A rep's own stats; the group median always covers every rep. For a manager the two are the same rows: reuse
		// the maps instead of querying, keying and sorting 26k groups a second time.
		Map<String, PriceGroupRow> allQuotedByKey = quotedByKey;
		Map<String, PriceGroupRow> allWonByKey = wonByKey;
		if (scoped != null) {
			allQuotedByKey = new TreeMap<>();
			allWonByKey = new TreeMap<>();
			for (PriceGroupRow r : repository.priceGroups(false, g, pf, pt, null)) {
				allQuotedByKey.put(key(r), r);
			}
			for (PriceGroupRow r : repository.priceGroups(true, g, pf, pt, null)) {
				allWonByKey.put(key(r), r);
			}
		}
		Set<String> keys = new java.util.TreeSet<>(quotedByKey.keySet());
		keys.addAll(wonByKey.keySet());

		Map<LocalDate, List<PriceGroup>> byBucket = new LinkedHashMap<>();
		for (String k : keys) {
			PriceGroupRow ref = quotedByKey.containsKey(k) ? quotedByKey.get(k) : wonByKey.get(k);
			PriceGroupRow q = quotedByKey.get(k);
			PriceGroupRow w = wonByKey.get(k);
			byBucket.computeIfAbsent(ref.bucket(), b -> new java.util.ArrayList<>())
					.add(new PriceGroup(ref.category(), ref.country(), ref.currency(), ref.incotermGroup(),
							ref.diameterBand(), ref.coating(), stats(q, flagPct), stats(w, flagPct),
							median(allQuotedByKey.get(k)), median(allWonByKey.get(k))));
		}
		List<PriceMapBucket> buckets = period.bucketStarts().stream()
				.map(b -> new PriceMapBucket(b, byBucket.getOrDefault(b, List.of()))).toList();
		return new PriceMapReport(new Period(pf, pt, g), buckets);
	}

	private static String key(PriceGroupRow r) {
		return r.bucket() + "|" + r.category() + "|" + r.country() + "|" + r.currency() + "|" + r.incotermGroup() + "|"
				+ r.diameterBand() + "|" + r.coating();
	}

	private static String median(PriceGroupRow r) {
		return r == null ? null : two(r.median());
	}

	private static PriceStats stats(PriceGroupRow r, BigDecimal flagPct) {
		if (r == null) {
			return null;
		}
		boolean flag = r.n() >= 2 && r.median().signum() > 0
				&& r.max().subtract(r.min()).multiply(HUNDRED).compareTo(r.median().multiply(flagPct)) > 0;
		return new PriceStats((int) r.n(), two(r.median()), two(r.min()), two(r.max()), two(r.p75().subtract(r.p25())), flag);
	}

	private static String two(BigDecimal v) {
		return v == null ? null : v.setScale(2, RoundingMode.HALF_UP).toPlainString();
	}


}
