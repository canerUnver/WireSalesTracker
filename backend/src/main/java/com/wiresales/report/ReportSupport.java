package com.wiresales.report;

import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.report.ReportDtos.MoneyAmount;
import com.wiresales.report.SalesReportDtos.BucketFigures;
import com.wiresales.report.SalesReportDtos.Figures;
import com.wiresales.report.SalesReportDtos.PricePerTon;
import com.wiresales.report.SalesReportDtos.Tons;
import com.wiresales.report.SalesReportDtos.WinRates;
import com.wiresales.report.SalesReportRepository.DecidedRow;
import com.wiresales.report.SalesReportRepository.MedianRow;
import com.wiresales.report.SalesReportRepository.MetricRow;
import com.wiresales.report.SalesReportRepository.PriceRow;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import com.wiresales.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;

/**
 * The one place for the rules shared by R1, R3, R4 and R5 (reporting-mvp.md, P4): period parsing, scope, per-currency
 * money, the "at least" tons rule, win rates and the rep rows. Queries live in {@link SalesReportRepository}.
 */
@Component
public class ReportSupport {

	/** A win rate needs at least this many decided quotes, otherwise it is null (too noisy to show). */
	static final int MIN_DECIDED = 5;
	static final int MAX_PAGE_SIZE = 200;

	private final ReportScope scope;
	private final BusinessClock clock;
	private final UserRepository users;

	public ReportSupport(ReportScope scope, BusinessClock clock, UserRepository users) {
		this.scope = scope;
		this.clock = clock;
		this.users = users;
	}

	ReportPeriod period(LocalDate from, LocalDate to, Granularity granularity, Set<Granularity> allowed,
			Granularity defaultGranularity) {
		return ReportPeriod.parse(from, to, granularity, allowed, defaultGranularity, clock.today());
	}

	LocalDate today() {
		return clock.today();
	}

	/** The rep the report is limited to: a rep's own id (403 for another id), the requested id or null for a manager. */
	UUID ownerScope(UUID repId) {
		return scope.ownerScope(repId).orElse(null);
	}

	/** For manager-only reports: 403 for a rep. */
	void requireManager() {
		scope.requireManager();
	}

	static int checkPageSize(int size) {
		if (size < 1 || size > MAX_PAGE_SIZE) {
			throw ApiException.validation("size", "1 ile " + MAX_PAGE_SIZE + " arasında olmalıdır.");
		}
		return size;
	}

	static int checkPage(int page) {
		if (page < 0) {
			throw ApiException.validation("page", "0 veya daha büyük olmalıdır.");
		}
		return page;
	}

	// ------------------------------------------------------------------ rep rows

	/**
	 * Users to show a row for. A requested/forced rep always gets a row (404 if unknown). Otherwise: every active rep
	 * plus any user (inactive reps, managers) that has data in the report.
	 */
	List<AppUser> repRows(UUID scoped, Set<UUID> idsWithData) {
		if (scoped != null) {
			return List.of(users.findById(scoped).orElseThrow(ApiException::notFound));
		}
		return users.findAll().stream()
				.filter(u -> (u.getRole() == Role.REP && u.isActive()) || idsWithData.contains(u.getId()))
				.sorted(Comparator.comparing(AppUser::getFullName, String.CASE_INSENSITIVE_ORDER).thenComparing(AppUser::getId))
				.toList();
	}

	// ------------------------------------------------------------------ figures

	/** Mutable total of count, tons and value per currency. */
	static final class Acc {
		long count;
		BigDecimal tons = BigDecimal.ZERO;
		long incomplete;
		final Map<String, BigDecimal> value = new TreeMap<>();

		Acc add(long count, BigDecimal tons, long incomplete, String currency, BigDecimal value) {
			this.count += count;
			this.tons = this.tons.add(tons);
			this.incomplete += incomplete;
			if (currency != null) {
				this.value.merge(currency, value, BigDecimal::add);
			}
			return this;
		}

		Acc add(MetricRow r) {
			return add(r.count(), r.tons(), r.incomplete(), r.currency(), r.value());
		}

		Figures figures() {
			return new Figures((int) count, tons(tons, incomplete), money(value));
		}
	}

	static Figures figures(Collection<MetricRow> rows) {
		Acc acc = new Acc();
		rows.forEach(acc::add);
		return acc.figures();
	}

	static Tons tons(BigDecimal tons, long incomplete) {
		return new Tons(tons.setScale(3, RoundingMode.HALF_UP).toPlainString(), (int) incomplete);
	}

	static List<MoneyAmount> money(Map<String, BigDecimal> byCurrency) {
		List<MoneyAmount> list = new ArrayList<>();
		new TreeMap<>(byCurrency).forEach((c, v) -> list.add(
				new MoneyAmount(Currency.valueOf(c), v.setScale(2, RoundingMode.HALF_UP).toPlainString())));
		return list;
	}

	/** One entry per bucket of the period, empty buckets included. */
	static List<BucketFigures> buckets(ReportPeriod period, Collection<MetricRow> rows) {
		Map<LocalDate, List<MetricRow>> byBucket = new LinkedHashMap<>();
		rows.forEach(r -> byBucket.computeIfAbsent(r.bucket(), k -> new ArrayList<>()).add(r));
		return period.bucketStarts().stream()
				.map(b -> new BucketFigures(b, figures(byBucket.getOrDefault(b, List.of())))).toList();
	}

	static <T> Map<UUID, List<T>> byOwner(Collection<T> rows, Function<T, UUID> owner) {
		Map<UUID, List<T>> map = new LinkedHashMap<>();
		rows.forEach(r -> map.computeIfAbsent(owner.apply(r), k -> new ArrayList<>()).add(r));
		return map;
	}

	// ------------------------------------------------------------------ price per ton

	/** Value / tons per category and currency; never blended across categories. */
	static List<PricePerTon> pricePerTon(Collection<PriceRow> rows) {
		Map<String, BigDecimal[]> sums = new TreeMap<>();
		Map<String, Integer> counts = new TreeMap<>();
		for (PriceRow r : rows) {
			String key = r.category() + "|" + r.currency();
			BigDecimal[] s = sums.computeIfAbsent(key, k -> new BigDecimal[] { BigDecimal.ZERO, BigDecimal.ZERO });
			s[0] = s[0].add(r.value());
			s[1] = s[1].add(r.tons());
			counts.merge(key, (int) r.n(), Integer::sum);
		}
		List<PricePerTon> list = new ArrayList<>();
		sums.forEach((key, s) -> {
			String[] parts = key.split("\\|");
			list.add(new PricePerTon(ProductCategory.valueOf(parts[0]), Currency.valueOf(parts[1]),
					s[0].divide(s[1], 2, RoundingMode.HALF_UP).toPlainString(), counts.get(key)));
		});
		return list;
	}

	// ------------------------------------------------------------------ win rates

	/**
	 * Win rate = won / (won + lost + expired) where lost/expired already exclude re-quoted and our-side quotes;
	 * winRateExclExpired leaves expired out of the denominator. Each is null under {@link #MIN_DECIDED} decided
	 * quotes. Tons win rate = sum(wonTons) / sum(totalTons) over decided quotes with complete tons, capped at 1.0.
	 * Assumption: the tons rate follows the same "under 5 decided quotes" null rule.
	 */
	static WinRates winRates(List<DecidedRow> decided, MedianRow median) {
		long won = 0;
		long lost = 0;
		long expired = 0;
		BigDecimal denom = BigDecimal.ZERO;
		BigDecimal num = BigDecimal.ZERO;
		for (DecidedRow d : decided) {
			won += d.won();
			lost += d.lost();
			expired += d.expired();
			denom = denom.add(d.tonsDenominator());
			num = num.add(d.tonsNumerator());
		}
		long all = won + lost + expired;
		String rate = all >= MIN_DECIDED ? ratio(won, all) : null;
		String exclExpired = won + lost >= MIN_DECIDED ? ratio(won, won + lost) : null;
		String tonsRate = null;
		String tonsRaw = null;
		if (all >= MIN_DECIDED && denom.signum() > 0) {
			BigDecimal raw = num.divide(denom, 4, RoundingMode.HALF_UP);
			tonsRaw = raw.toPlainString();
			tonsRate = raw.min(BigDecimal.ONE.setScale(4)).toPlainString();
		}
		return new WinRates((int) all, rate, exclExpired, tonsRate, tonsRaw,
				median == null || median.median() == null ? null : one(median.median()),
				median == null ? 0 : (int) median.n());
	}

	static String ratio(long numerator, long denominator) {
		return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 4, RoundingMode.HALF_UP)
				.toPlainString();
	}

	/** One decimal, for medians. */
	static String one(BigDecimal value) {
		return value.setScale(1, RoundingMode.HALF_UP).toPlainString();
	}
}
