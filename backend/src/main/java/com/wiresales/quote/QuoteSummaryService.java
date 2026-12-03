package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteDtos.QuoteSummaryReport;
import com.wiresales.quote.QuoteDtos.RepSummary;
import com.wiresales.quote.QuoteDtos.SummaryCount;
import com.wiresales.quote.QuoteDtos.SummaryMoney;
import com.wiresales.quote.QuoteDtos.SummaryTons;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manager summary of the tracker (v1.1) for a {@code sentAt} range: per rep and overall the quote count per status,
 * quoted tons, won tons and won value per currency, the win rate and the lost reasons and competitor origins. Money
 * is never summed across currencies; tons that include incomplete quotes carry {@code incomplete = true} (the app
 * shows "at least"). A partial win counts only its won part (wonTotal, wonTotalTons).
 */
@Service
public class QuoteSummaryService {

	/** Quotes that were actually sent; DRAFT, SUPERSEDED and NOT_QUOTED never count. */
	private static final List<QuoteStatus> COUNTED = List.of(QuoteStatus.SENT, QuoteStatus.NEGOTIATING, QuoteStatus.WON,
			QuoteStatus.LOST, QuoteStatus.EXPIRED);

	private final QuoteRepository quotes;
	private final UserRepository users;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public QuoteSummaryService(QuoteRepository quotes, UserRepository users, CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.quotes = quotes;
		this.users = users;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/** Default range: the current Istanbul month. 403 for a rep. */
	@Transactional(readOnly = true)
	public QuoteSummaryReport summary(LocalDate from, LocalDate to) {
		currentUser.requireManager();
		LocalDate today = clock.today();
		LocalDate f = from != null ? from : today.withDayOfMonth(1);
		LocalDate t = to != null ? to : today.withDayOfMonth(today.lengthOfMonth());
		if (f.isAfter(t)) {
			throw ApiException.validation("from", "Başlangıç tarihi bitiş tarihinden sonra olamaz.");
		}
		if (t.isAfter(f.plusYears(com.wiresales.report.ReportPeriod.MAX_YEARS))) {
			throw ApiException.validation("to", com.wiresales.report.ReportPeriod.MAX_RANGE_MESSAGE);
		}
		// One GROUP BY per figure instead of loading every quote of the range (and its lines) into memory.
		Map<UUID, Agg> byOwner = new LinkedHashMap<>();
		Agg overall = new Agg();
		for (Object[] r : quotes.summaryByOwnerAndStatus(COUNTED, f, t)) {
			QuoteStatus status = (QuoteStatus) r[1];
			int count = ((Number) r[2]).intValue();
			BigDecimal tons = (BigDecimal) r[3];
			boolean incomplete = ((Number) r[4]).longValue() > 0;
			BigDecimal wonTons = (BigDecimal) r[5];
			boolean wonIncomplete = ((Number) r[6]).longValue() > 0;
			for (Agg a : List.of(byOwner.computeIfAbsent((UUID) r[0], k -> new Agg()), overall)) {
				a.counts.merge(status, count, Integer::sum);
				a.quoted = a.quoted.add(tons == null ? BigDecimal.ZERO : tons);
				a.quotedIncomplete |= incomplete;
				if (status == QuoteStatus.WON) {
					a.won = a.won.add(wonTons == null ? BigDecimal.ZERO : wonTons);
					a.wonIncomplete |= wonIncomplete;
				}
			}
		}
		for (Object[] r : quotes.summaryWonValue(f, t)) {
			String currency = ((QuoteEnums.Currency) r[1]).name();
			for (Agg a : List.of(byOwner.get((UUID) r[0]), overall)) {
				a.value.merge(currency, (BigDecimal) r[2], BigDecimal::add);
			}
		}
		for (Object[] r : quotes.summaryLost(f, t)) {
			int count = ((Number) r[3]).intValue();
			for (Agg a : List.of(byOwner.get((UUID) r[0]), overall)) {
				if (r[1] != null) {
					a.reasons.merge((LostReason) r[1], count, Integer::sum);
				}
				if (r[2] != null) {
					a.origins.merge((CompetitorOrigin) r[2], count, Integer::sum);
				}
			}
		}
		Map<UUID, AppUser> owners = new LinkedHashMap<>();
		users.findAllById(byOwner.keySet()).forEach(u -> owners.put(u.getId(), u));

		List<RepSummary> reps = byOwner.entrySet().stream().map(e -> {
			AppUser u = owners.get(e.getKey());
			return row(e.getKey(), u == null ? null : u.getFullName(), u == null || u.isActive(), e.getValue());
		}).sorted(Comparator.comparing((RepSummary r) -> r.repName() == null ? "" : r.repName().toLowerCase())
				.thenComparing(RepSummary::repId, Comparator.nullsFirst(Comparator.naturalOrder())))
				.toList();
		return new QuoteSummaryReport(f, t, row(null, null, true, overall), reps);
	}

	/** Running totals of one rep (or of everybody). */
	private static final class Agg {
		final Map<QuoteStatus, Integer> counts = new EnumMap<>(QuoteStatus.class);
		BigDecimal quoted = BigDecimal.ZERO;
		boolean quotedIncomplete;
		BigDecimal won = BigDecimal.ZERO;
		boolean wonIncomplete;
		final Map<String, BigDecimal> value = new TreeMap<>();
		final Map<LostReason, Integer> reasons = new EnumMap<>(LostReason.class);
		final Map<CompetitorOrigin, Integer> origins = new EnumMap<>(CompetitorOrigin.class);

		Agg() {
			COUNTED.forEach(s -> counts.put(s, 0));
		}
	}

	private static RepSummary row(UUID repId, String name, boolean active, Agg a) {
		Map<QuoteStatus, Integer> counts = a.counts;
		int decided = counts.get(QuoteStatus.WON) + counts.get(QuoteStatus.LOST) + counts.get(QuoteStatus.EXPIRED);
		String winRate = decided == 0 ? null : BigDecimal.valueOf(counts.get(QuoteStatus.WON))
				.divide(BigDecimal.valueOf(decided), 4, RoundingMode.HALF_UP).toPlainString();
		List<SummaryMoney> money = a.value.entrySet().stream().map(e -> new SummaryMoney(
				QuoteEnums.Currency.valueOf(e.getKey()), e.getValue().setScale(2, RoundingMode.HALF_UP).toPlainString()))
				.toList();
		return new RepSummary(repId, name, active, counts, tons(a.quoted, a.quotedIncomplete), tons(a.won, a.wonIncomplete),
				money, winRate, a.reasons.entrySet().stream().map(e -> new SummaryCount<>(e.getKey(), e.getValue())).toList(),
				a.origins.entrySet().stream().map(e -> new SummaryCount<>(e.getKey(), e.getValue())).toList());
	}

	private static SummaryTons tons(BigDecimal tons, boolean incomplete) {
		return new SummaryTons(tons.setScale(3, RoundingMode.HALF_UP).toPlainString(), incomplete);
	}
}
