package com.wiresales.report;

import com.wiresales.common.BusinessClock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * Native aggregate queries of R1, R3, R4 and R5. Everything is computed in PostgreSQL (GROUP BY, percentile_cont);
 * no quote entities are loaded. All dates are Istanbul dates (won_at, missed_at, sent_at are plain dates; activity
 * timestamps are converted with AT TIME ZONE). SUPERSEDED and DRAFT quotes never match.
 */
@Repository
public class SalesReportRepository {

	/** "q.lost_reason is an our-side reason" (null-safe). */
	static final String OUR_SIDE = "coalesce(q.lost_reason, '') in ('PRICE_WITHDRAWN_OUR_SIDE', 'CAPACITY_DECLINED')";
	/** A quote that was duplicated into a quote that is not a DRAFT: the chain is counted once, at its last quote. */
	/**
	 * The redundant "is not null" lets PostgreSQL use the small partial index ix_quote_requoted_source (V16) instead of
	 * scanning all quotes to build the hash of re-quoted ids.
	 */
	static final String REQUOTED = "exists (select 1 from quote r where r.source_quote_id = q.id and r.source_quote_id is not null "
			+ "and r.status not in ('DRAFT', 'NOT_QUOTED'))";
	private static final String ACTIVITY_DATE = "cast(a.created_at at time zone 'Europe/Istanbul' as date)";

	/** The three date-driven metrics and the columns they read. */
	public enum Metric {
		SENT("q.sent_at", "q.status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED')", "q.quote_total",
				"q.total_tons", "q.tons_incomplete"),
		WON("q.won_at", "q.status = 'WON'", "q.won_total", "q.won_total_tons", "coalesce(q.won_tons_incomplete, false)"),
		/** WON quotes whose order is confirmed / cancelled (subsets of WON; R3 itself is unchanged). */
		WON_CONFIRMED("q.won_at", "q.status = 'WON' and q.order_status = 'CONFIRMED'", "q.won_total", "q.won_total_tons",
				"coalesce(q.won_tons_incomplete, false)"),
		WON_CANCELLED("q.won_at", "q.status = 'WON' and q.order_status = 'CANCELLED'", "q.won_total", "q.won_total_tons",
				"coalesce(q.won_tons_incomplete, false)"),
		/** Auto-closed orders: won but never became an order ("Kazanıldı, siparişe dönmedi"). */
		WON_AUTO_CLOSED("q.won_at", "q.status = 'WON' and q.order_status = 'CANCELLED' and q.cancel_reason = 'AUTO_CLOSED'", "q.won_total",
				"q.won_total_tons", "coalesce(q.won_tons_incomplete, false)"),
		MISSED("q.missed_at", "q.status in ('LOST', 'EXPIRED')", "q.quote_total", "q.total_tons", "q.tons_incomplete");

		final String date;
		final String status;
		final String value;
		final String tons;
		final String incomplete;

		Metric(String date, String status, String value, String tons, String incomplete) {
			this.date = date;
			this.status = status;
			this.value = value;
			this.tons = tons;
			this.incomplete = incomplete;
		}
	}

	/** Grouped by bucket (null = no bucket), owner, currency, status and the re-quoted / our-side flags. */
	public record MetricRow(LocalDate bucket, UUID ownerId, String currency, String status, boolean requoted,
			boolean ourSide, long count, BigDecimal tons, long incomplete, BigDecimal value) {
	}

	public record DecidedRow(LocalDate bucket, UUID ownerId, long won, long lost, long expired, BigDecimal tonsDenominator,
			BigDecimal tonsNumerator) {
	}

	public record MedianRow(LocalDate bucket, UUID ownerId, BigDecimal median, long n) {
	}

	public record PriceRow(UUID ownerId, String category, String currency, BigDecimal value, BigDecimal tons, long n) {
	}

	public record CountryRow(String country, String currency, long count, BigDecimal tons, long incomplete,
			BigDecimal value) {
	}

	public record PartialRow(String currency, long count, BigDecimal shortfallValue, BigDecimal shortfallTons,
			long tonsIncomplete) {
	}

	public record ReasonRow(String reason, long count, BigDecimal tons, long incomplete) {
	}

	public record WonListRow(UUID id, String quoteNo, UUID customerId, String customer, String country, UUID ownerId, String rep,
			LocalDate wonAt, BigDecimal wonTons, boolean wonTonsIncomplete, BigDecimal wonValue, String currency,
			String incoterm, String namedPlace, Integer advancePercent, String balanceMethod, String paymentNote,
			Integer leadTimeMin, Integer leadTimeMax, String orderReference, boolean partial) {
	}

	public record MissedListRow(UUID id, String quoteNo, UUID customerId, String customer, String country, UUID ownerId, String rep,
			LocalDate missedAt, String status, String reason, boolean ourSide, boolean requoted,
			String competitorOrigin, BigDecimal competitorPrice, BigDecimal tons, boolean tonsIncomplete,
			BigDecimal value, String currency) {
	}

	public record RepOption(UUID repId, String repName) {
	}

	public record MissedOptions(List<String> reasons, List<String> competitorOrigins, List<String> countries,
			List<RepOption> reps) {
	}

	/** Cancelled orders per owner and reason (key may be null for data without a reason). */
	public record CancelledRow(UUID ownerId, String reason, long count, BigDecimal tons, long incomplete) {
	}

	/** A WON quote still awaiting order confirmation. */
	public record AwaitingRow(UUID id, String quoteNo, String customer, String country, UUID ownerId, String rep,
			LocalDate wonAt, BigDecimal wonTons, boolean wonTonsIncomplete, BigDecimal wonValue, String currency,
			String piNo, LocalDate piDate, Integer advancePercent, String balanceMethod, LocalDate advanceReceivedAt,
			LocalDate lcReceivedAt, LocalDate orderRestoredAt) {
	}

	/** One status of the BE-16 cohort: tons of the whole quotes, and for WON the won part and the unwon shortfall. */
	public record OutcomeRow(String status, long count, BigDecimal tons, long incomplete, BigDecimal wonTons,
			long wonIncomplete, BigDecimal shortfallTons, long shortfallIncomplete) {
	}

	public record OverdueRow(UUID ownerId, long count, BigDecimal medianDays) {
	}

	public record ChannelRow(LocalDate bucket, UUID userId, String channel, long count) {
	}

	public record ExpiredContactRow(UUID ownerId, long expired, long withoutContact) {
	}

	public record DecidedFollowUpRow(UUID ownerId, long decided, long followUps) {
	}

	private final EntityManager em;

	public SalesReportRepository(EntityManager em) {
		this.em = em;
	}

	// --------------------------------------------------------------- shared metrics

	public List<MetricRow> metric(Metric m, Granularity unit, LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select " + bucket(unit, m.date) + ", q.owner_id, q.currency, q.status, "
				+ (m == Metric.MISSED ? REQUOTED : "false") + ", " + (m == Metric.MISSED ? OUR_SIDE : "false")
				+ ", count(*), coalesce(sum(" + m.tons + "), 0), count(*) filter (where " + m.incomplete + "), "
				+ "coalesce(sum(" + m.value + "), 0) from quote q where " + m.status + " and " + m.date
				+ " between :from and :to" + f.sql() + " group by 1, 2, 3, 4, 5, 6";
		return rows(sql, p).stream().map(r -> new MetricRow(date(r[0]), (UUID) r[1], (String) r[2], (String) r[3],
				(Boolean) r[4], (Boolean) r[5], num(r[6]), dec(r[7]), num(r[8]), dec(r[9]))).toList();
	}

	/**
	 * Decided quotes for win rates: WON by won_at, and LOST/EXPIRED by missed_at minus re-quoted and our-side ones.
	 * The tons columns only cover quotes with complete tons (capped-rate inputs).
	 */
	public List<DecidedRow> decided(Granularity unit, LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select bucket, owner_id, count(*) filter (where kind = 'W'), count(*) filter (where kind = 'L'), "
				+ "count(*) filter (where kind = 'E'), coalesce(sum(denom), 0), coalesce(sum(num), 0) from ("
				+ "select " + bucket(unit, "q.won_at") + " as bucket, q.owner_id, 'W' as kind, "
				+ "case when not q.tons_incomplete and not coalesce(q.won_tons_incomplete, false) then q.total_tons end as denom, "
				+ "case when not q.tons_incomplete and not coalesce(q.won_tons_incomplete, false) then q.won_total_tons end as num "
				+ "from quote q where q.status = 'WON' and q.won_at between :from and :to" + f.sql()
				+ " union all select " + bucket(unit, "q.missed_at") + ", q.owner_id, "
				+ "case when q.status = 'EXPIRED' then 'E' else 'L' end, "
				+ "case when not q.tons_incomplete then q.total_tons end, cast(0 as numeric) "
				+ "from quote q where q.status in ('LOST', 'EXPIRED') and q.missed_at between :from and :to and not "
				+ REQUOTED + " and not " + OUR_SIDE + f.sql() + ") d group by 1, 2";
		return rows(sql, p).stream().map(r -> new DecidedRow(date(r[0]), (UUID) r[1], num(r[2]), num(r[3]), num(r[4]),
				dec(r[5]), dec(r[6]))).toList();
	}

	/** Median calendar days from sentAt to wonAt of quotes won in the period. */
	public List<MedianRow> medianDaysToWin(Granularity unit, LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select " + bucket(unit, "q.won_at") + ", q.owner_id, "
				+ "percentile_cont(0.5) within group (order by (q.won_at - q.sent_at)), count(*) from quote q "
				+ "where q.status = 'WON' and q.sent_at is not null and q.won_at between :from and :to" + f.sql()
				+ " group by 1, 2";
		return rows(sql, p).stream()
				.map(r -> new MedianRow(date(r[0]), (UUID) r[1], decOrNull(r[2]), num(r[3]))).toList();
	}

	/** Won value / won tons per product category and currency from won lines with known tons (D4). */
	public List<PriceRow> pricePerTon(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select q.owner_id, l.product_category, q.currency, sum(l.won_value), sum(l.won_tons), count(*) "
				+ "from quote_line l join quote q on q.id = l.quote_id where q.status = 'WON' and q.won_at between "
				+ ":from and :to and l.won_tons > 0" + f.sql() + " group by 1, 2, 3";
		return rows(sql, p).stream().map(r -> new PriceRow((UUID) r[0], (String) r[1], (String) r[2], dec(r[3]),
				dec(r[4]), num(r[5]))).toList();
	}

	// ------------------------------------------------------------------------- R3

	public List<CountryRow> wonByCountry(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select c.country_code, q.currency, count(*), coalesce(sum(q.won_total_tons), 0), "
				+ "count(*) filter (where coalesce(q.won_tons_incomplete, false)), coalesce(sum(q.won_total), 0) "
				+ "from quote q join customer c on c.id = q.customer_id where q.status = 'WON' and q.won_at between "
				+ ":from and :to" + f.sql() + " group by 1, 2";
		return rows(sql, p).stream().map(r -> new CountryRow((String) r[0], (String) r[1], num(r[2]), dec(r[3]),
				num(r[4]), dec(r[5]))).toList();
	}

	public List<PartialRow> partialWins(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String complete = "not q.tons_incomplete and not coalesce(q.won_tons_incomplete, false)";
		String sql = "select q.currency, count(*), coalesce(sum(q.quote_total - q.won_total), 0), "
				+ "coalesce(sum(case when " + complete + " then q.total_tons - q.won_total_tons end), 0), "
				+ "count(*) filter (where not (" + complete + ")) from quote q where q.status = 'WON' and q.won_at "
				+ "between :from and :to and q.won_total < q.quote_total" + f.sql() + " group by 1";
		return rows(sql, p).stream().map(r -> new PartialRow((String) r[0], num(r[1]), dec(r[2]), dec(r[3]), num(r[4])))
				.toList();
	}

	public long countWon(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		return num(single("select count(*) from quote q where q.status = 'WON' and q.won_at between :from and :to"
				+ f.sql(), p));
	}

	public List<WonListRow> wonList(LocalDate from, LocalDate to, ReportFilter f, ReportSort sort, int page, int size) {
		Map<String, Object> p = period(from, to, f);
		p.put("limit", size);
		p.put("offset", page * size);
		String sql = "select q.id, q.quote_no, c.id, c.name, c.country_code, q.owner_id, u.full_name, q.won_at, "
				+ "q.won_total_tons, coalesce(q.won_tons_incomplete, false), q.won_total, q.currency, q.incoterm, "
				+ "q.named_place, q.advance_percent, q.balance_method, q.payment_note, q.lead_time_weeks_min, "
				+ "q.lead_time_weeks_max, q.order_reference, (q.won_total < q.quote_total) from quote q "
				+ "join customer c on c.id = q.customer_id join app_user u on u.id = q.owner_id "
				+ "where q.status = 'WON' and q.won_at between :from and :to" + f.sql()
				+ " order by " + orderBy(sort, WON_SORT, "q.won_at") + " limit :limit offset :offset";
		return rows(sql, p).stream().map(r -> new WonListRow((UUID) r[0], (String) r[1], (UUID) r[2], (String) r[3], (String) r[4],
				(UUID) r[5], (String) r[6], date(r[7]), decOrNull(r[8]), (Boolean) r[9], decOrNull(r[10]), (String) r[11],
				(String) r[12], (String) r[13], intOrNull(r[14]), (String) r[15], (String) r[16], intOrNull(r[17]),
				intOrNull(r[18]), (String) r[19], (Boolean) r[20])).toList();
	}

	// ------------------------------------------------------------------------- R4

	public List<ReasonRow> missedReasons(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select coalesce(q.lost_reason, 'NO_REASON_YET'), count(*), coalesce(sum(q.total_tons), 0), "
				+ "count(*) filter (where q.tons_incomplete) from quote q where q.status in ('LOST', 'EXPIRED') "
				+ "and q.missed_at between :from and :to and not " + REQUOTED + f.sql() + " group by 1";
		return rows(sql, p).stream().map(r -> new ReasonRow((String) r[0], num(r[1]), dec(r[2]), num(r[3]))).toList();
	}

	/** EXPIRED, not re-quoted, validUntil within the last 30 days. A snapshot: ignores the period. */
	public long recoverable(LocalDate today, ReportFilter f) {
		Map<String, Object> p = new HashMap<>();
		f.bindTo(p);
		p.put("since", today.minusDays(30));
		p.put("today", today);
		return num(single("select count(*) from quote q where q.status = 'EXPIRED' and q.valid_until between :since "
				+ "and :today and not " + REQUOTED + f.sql(), p));
	}

	/** Missed in the period (re-quoted excluded) with no FOLLOW_UP activity at all. */
	public long missedWithoutFollowUp(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		return num(single("select count(*) from quote q where q.status in ('LOST', 'EXPIRED') and q.missed_at between "
				+ ":from and :to and not " + REQUOTED + " and not exists (select 1 from quote_activity a where "
				+ "a.quote_id = q.id and a.type = 'FOLLOW_UP')" + f.sql(), p));
	}

	public long countMissed(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		return num(single("select count(*) from quote q where q.status in ('LOST', 'EXPIRED') and q.missed_at between "
				+ ":from and :to" + f.sql(), p));
	}

	public List<MissedListRow> missedList(LocalDate from, LocalDate to, ReportFilter f, ReportSort sort, int page, int size) {
		Map<String, Object> p = period(from, to, f);
		p.put("limit", size);
		p.put("offset", page * size);
		String sql = "select q.id, q.quote_no, c.id, c.name, c.country_code, q.owner_id, u.full_name, q.missed_at, q.status, "
				+ "q.lost_reason, " + OUR_SIDE + ", " + REQUOTED + ", q.competitor_origin, q.competitor_price, "
				+ "q.total_tons, q.tons_incomplete, q.quote_total, q.currency from quote q "
				+ "join customer c on c.id = q.customer_id join app_user u on u.id = q.owner_id "
				+ "where q.status in ('LOST', 'EXPIRED') and q.missed_at between :from and :to" + f.sql()
				+ " order by " + orderBy(sort, MISSED_SORT, "q.missed_at") + " limit :limit offset :offset";
		return rows(sql, p).stream().map(r -> new MissedListRow((UUID) r[0], (String) r[1], (UUID) r[2], (String) r[3], (String) r[4],
				(UUID) r[5], (String) r[6], date(r[7]), (String) r[8], (String) r[9], (Boolean) r[10], (Boolean) r[11],
				(String) r[12], decOrNull(r[13]), dec(r[14]), (Boolean) r[15], dec(r[16]), (String) r[17])).toList();
	}
	/**
	 * ORDER BY expressions per sort key. Text keys use the Turkish ICU collation tr_icu (V14), like the customer list.
	 * {@code value} orders by currency first and the amount second, so amounts in different currencies are never compared.
	 * Status, reason, competitor and incoterm sort by their code, not by the label the UI shows.
	 */
	static final Map<String, List<String>> WON_SORT = Map.of("date", List.of("q.won_at"),
			"customer", List.of("c.name collate tr_icu"), "rep", List.of("u.full_name collate tr_icu"),
			"tons", List.of("q.won_total_tons"), "value", List.of("q.currency", "q.won_total"),
			"incoterm", List.of("q.incoterm"));
	static final Map<String, List<String>> MISSED_SORT = Map.of("date", List.of("q.missed_at"),
			"customer", List.of("c.name collate tr_icu"), "rep", List.of("u.full_name collate tr_icu"),
			"status", List.of("q.status"), "reason", List.of("q.lost_reason"), "competitor", List.of("q.competitor_origin"),
			"tons", List.of("q.total_tons"), "value", List.of("q.currency", "q.quote_total"));

	/** Key expressions (NULLs last), then the stable tail: newest date, quote number and the unique id as tie-breakers. */
	private static String orderBy(ReportSort sort, Map<String, List<String>> keys, String dateColumn) {
		String dir = sort.desc() ? " desc" : " asc";
		boolean byDate = ReportSort.DEFAULT_KEY.equals(sort.key());
		StringBuilder sb = new StringBuilder();
		for (String expr : keys.get(sort.key())) {
			sb.append(expr).append(dir).append(byDate ? ", " : " nulls last, ");
		}
		if (!byDate) {
			sb.append(dateColumn).append(" desc, ");
			dir = " desc";
		}
		return sb.append("q.quote_no").append(dir).append(", q.id").append(dir).toString();
	}

	/** Distinct values of the missed list in the period for the filter drop-downs (rep scope only, no other filters). */
	public MissedOptions missedOptions(LocalDate from, LocalDate to, ReportFilter scope) {
		Map<String, Object> p = period(from, to, scope);
		String base = " from quote q join customer c on c.id = q.customer_id join app_user u on u.id = q.owner_id "
				+ "where q.status in ('LOST', 'EXPIRED') and q.missed_at between :from and :to" + scope.sql();
		List<String> reasons = column("select distinct q.lost_reason" + base + " and q.lost_reason is not null order by 1", p);
		List<String> origins = column("select distinct q.competitor_origin" + base + " and q.competitor_origin is not null order by 1", p);
		List<String> countries = column("select distinct c.country_code" + base + " order by 1", p);
		List<RepOption> reps = rows("select q.owner_id, u.full_name" + base + " group by q.owner_id, u.full_name order by u.full_name collate tr_icu, q.owner_id", p)
				.stream().map(r -> new RepOption((UUID) r[0], (String) r[1])).toList();
		return new MissedOptions(reasons, origins, countries, reps);
	}

	@SuppressWarnings("unchecked")
	private List<String> column(String sql, Map<String, Object> params) {
		return query(sql, params).getResultList();
	}

	/**
	 * BE-16 cohort: quotes sent in the period per status (SUPERSEDED and re-quoted quotes are left out, so a chain counts
	 * once). For WON quotes the tons split into the won part and the shortfall (never negative), so they add up exactly.
	 */
	public List<OutcomeRow> quotedOutcome(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String won = "q.status = 'WON'";
		String total = "coalesce(q.total_tons, 0)";
		String wonTons = "coalesce(q.won_total_tons, 0)";
		String sql = "select q.status, count(*), coalesce(sum(" + total + "), 0), count(*) filter (where q.tons_incomplete), "
				+ "coalesce(sum(case when " + won + " then least(" + wonTons + ", " + total + ") end), 0), "
				+ "count(*) filter (where " + won + " and coalesce(q.won_tons_incomplete, false)), "
				+ "coalesce(sum(case when " + won + " then greatest(" + total + " - " + wonTons + ", 0) end), 0), "
				+ "count(*) filter (where " + won + " and " + total + " > " + wonTons
				+ " and (q.tons_incomplete or coalesce(q.won_tons_incomplete, false))) from quote q "
				+ "where q.status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED') and q.sent_at between :from and :to "
				+ "and not " + REQUOTED + f.sql() + " group by q.status";
		return rows(sql, p).stream().map(r -> new OutcomeRow((String) r[0], num(r[1]), dec(r[2]), num(r[3]), dec(r[4]),
				num(r[5]), dec(r[6]), num(r[7]))).toList();
	}

	// ------------------------------------------------------------------------- R5

	/** Live quotes whose next follow-up date has passed (snapshot). */
	public List<OverdueRow> overdue(LocalDate today, UUID ownerId) {
		Map<String, Object> p = new HashMap<>();
		p.put("today", today);
		ReportFilter f = ReportFilter.owner(ownerId);
		f.bindTo(p);
		String sql = "select q.owner_id, count(*), percentile_cont(0.5) within group (order by "
				+ "(cast(:today as date) - q.next_follow_up_date)) from quote q where q.status in ('SENT', 'NEGOTIATING') "
				+ "and q.next_follow_up_date < :today" + f.sql() + " group by 1";
		return rows(sql, p).stream().map(r -> new OverdueRow((UUID) r[0], num(r[1]), decOrNull(r[2]))).toList();
	}

	/** FOLLOW_UP activities by the user who logged them, by Istanbul activity date. unit null = no buckets. */
	public List<ChannelRow> followUps(Granularity unit, LocalDate from, LocalDate to, UUID userId) {
		Map<String, Object> p = new HashMap<>();
		// Range on the raw timestamptz (index-friendly) instead of converting every row to an Istanbul date.
		p.put("fromTs", from.atStartOfDay(BusinessClock.ZONE).toInstant());
		p.put("toTs", to.plusDays(1).atStartOfDay(BusinessClock.ZONE).toInstant());
		String user = "";
		if (userId != null) {
			user = " and a.user_id = :userId";
			p.put("userId", userId);
		}
		String sql = "select " + bucket(unit, ACTIVITY_DATE) + ", a.user_id, a.channel, count(*) from quote_activity a "
				+ "join quote q on q.id = a.quote_id where a.type = 'FOLLOW_UP' and a.user_id is not null and "
				+ "q.status not in ('DRAFT', 'SUPERSEDED', 'NOT_QUOTED') and a.created_at >= :fromTs and a.created_at < :toTs" + user
				+ " group by 1, 2, 3";
		return rows(sql, p).stream().map(r -> new ChannelRow(date(r[0]), (UUID) r[1], (String) r[2], num(r[3]))).toList();
	}

	/** Median Mon-Fri business days from sentAt to the first follow-up, for quotes sent in the period. */
	public List<MedianRow> firstFollowUpBusinessDays(LocalDate from, LocalDate to, UUID ownerId) {
		ReportFilter f = ReportFilter.owner(ownerId);
		Map<String, Object> p = period(from, to, f);
		String sql = "select x.owner_id, percentile_cont(0.5) within group (order by x.bd), count(*) "
				+ "from (select q.owner_id, business_days_between(q.sent_at, fu.d) as bd "
				+ "from quote q join lateral (select min(" + ACTIVITY_DATE
				+ ") as d from quote_activity a where a.quote_id = q.id and a.type = 'FOLLOW_UP') fu on fu.d is not null "
				+ "where q.status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED') and q.sent_at between :from and :to"
				+ f.sql() + ") x group by x.owner_id";
		return rows(sql, p).stream().map(r -> new MedianRow(null, (UUID) r[0], decOrNull(r[1]), num(r[2]))).toList();
	}

	/** Quotes that reached EXPIRED (missed_at in the period) and how many of them never had a follow-up. */
	public List<ExpiredContactRow> expiredWithoutContact(LocalDate from, LocalDate to, UUID ownerId) {
		ReportFilter f = ReportFilter.owner(ownerId);
		Map<String, Object> p = period(from, to, f);
		String sql = "select q.owner_id, count(*), count(*) filter (where not exists (select 1 from quote_activity a "
				+ "where a.quote_id = q.id and a.type = 'FOLLOW_UP')) from quote q where q.status in ('LOST', 'EXPIRED') "
				+ "and q.missed_at between :from and :to and exists (select 1 from quote_activity e where "
				+ "e.quote_id = q.id and e.type = 'STATUS_CHANGE' and e.to_status = 'EXPIRED')" + f.sql() + " group by 1";
		return rows(sql, p).stream().map(r -> new ExpiredContactRow((UUID) r[0], num(r[1]), num(r[2]))).toList();
	}

	/** Decided quotes (won by wonAt, missed by missedAt) and all follow-ups logged on them. */
	public List<DecidedFollowUpRow> decidedFollowUps(LocalDate from, LocalDate to, UUID ownerId) {
		ReportFilter f = ReportFilter.owner(ownerId);
		Map<String, Object> p = period(from, to, f);
		String sql = "select q.owner_id, count(*), coalesce(sum((select count(*) from quote_activity a where "
				+ "a.quote_id = q.id and a.type = 'FOLLOW_UP')), 0) from quote q where ((q.status = 'WON' and "
				+ "q.won_at between :from and :to) or (q.status in ('LOST', 'EXPIRED') and q.missed_at between :from "
				+ "and :to))" + f.sql() + " group by 1";
		return rows(sql, p).stream().map(r -> new DecidedFollowUpRow((UUID) r[0], num(r[1]), num(r[2]))).toList();
	}

	// ------------------------------------------------------------------------- R23

	/** Median calendar days from wonAt to confirmedAt of confirmed orders won in the period (per owner, or overall). */
	public List<MedianRow> medianDaysToConfirm(boolean byOwner, LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select cast(null as date), " + (byOwner ? "q.owner_id" : "cast(null as uuid)")
				+ ", percentile_cont(0.5) within group (order by (q.confirmed_at - q.won_at)), count(*) from quote q "
				+ "where q.status = 'WON' and q.order_status = 'CONFIRMED' and q.confirmed_at is not null "
				+ "and q.won_at between :from and :to" + f.sql() + " group by 1, 2";
		return rows(sql, p).stream()
				.map(r -> new MedianRow(null, (UUID) r[1], decOrNull(r[2]), num(r[3]))).toList();
	}

	public List<CancelledRow> cancelledByReason(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select q.owner_id, q.cancel_reason, count(*), coalesce(sum(q.won_total_tons), 0), "
				+ "count(*) filter (where coalesce(q.won_tons_incomplete, false)) from quote q where q.status = 'WON' "
				+ "and q.order_status = 'CANCELLED' and q.won_at between :from and :to" + f.sql() + " group by 1, 2";
		return rows(sql, p).stream()
				.map(r -> new CancelledRow((UUID) r[0], (String) r[1], num(r[2]), dec(r[3]), num(r[4]))).toList();
	}

	/** Orders won in the period that still await confirmation, oldest win first. */
	public List<AwaitingRow> awaitingConfirmation(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = period(from, to, f);
		String sql = "select q.id, q.quote_no, c.name, c.country_code, q.owner_id, u.full_name, q.won_at, q.won_total_tons, "
				+ "coalesce(q.won_tons_incomplete, false), q.won_total, q.currency, q.pi_no, q.pi_date, q.advance_percent, "
				+ "q.balance_method, q.advance_received_at, q.lc_received_at, q.order_restored_at from quote q "
				+ "join customer c on c.id = q.customer_id join app_user u on u.id = q.owner_id where q.status = 'WON' "
				+ "and q.order_status = 'AWAITING_CONFIRMATION' and q.won_at between :from and :to" + f.sql()
				+ " order by q.won_at, q.quote_no, q.id";
		return rows(sql, p).stream().map(r -> new AwaitingRow((UUID) r[0], (String) r[1], (String) r[2], (String) r[3],
				(UUID) r[4], (String) r[5], date(r[6]), decOrNull(r[7]), (Boolean) r[8], decOrNull(r[9]), (String) r[10],
				(String) r[11], date(r[12]), r[13] == null ? null : ((Number) r[13]).intValue(), (String) r[14], date(r[15]),
				date(r[16]), date(r[17]))).toList();
	}

	// ------------------------------------------------------------------ plumbing

	private static String bucket(Granularity unit, String dateExpr) {
		return unit == null ? "cast(null as date)"
				: "cast(date_trunc('" + unit.sqlUnit() + "', cast(" + dateExpr + " as timestamp)) as date)";
	}

	private static Map<String, Object> period(LocalDate from, LocalDate to, ReportFilter f) {
		Map<String, Object> p = new HashMap<>();
		p.put("from", from);
		p.put("to", to);
		f.bindTo(p);
		return p;
	}

	private Query query(String sql, Map<String, Object> params) {
		Query q = em.createNativeQuery(sql);
		params.forEach(q::setParameter);
		return q;
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> rows(String sql, Map<String, Object> params) {
		return query(sql, params).getResultList();
	}

	private Object single(String sql, Map<String, Object> params) {
		return query(sql, params).getSingleResult();
	}

	private static long num(Object o) {
		return o == null ? 0 : ((Number) o).longValue();
	}

	private static Integer intOrNull(Object o) {
		return o == null ? null : ((Number) o).intValue();
	}

	private static BigDecimal dec(Object o) {
		return o == null ? BigDecimal.ZERO : decOrNull(o);
	}

	private static BigDecimal decOrNull(Object o) {
		if (o == null) {
			return null;
		}
		return o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
	}

	private static LocalDate date(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof LocalDate d) {
			return d;
		}
		if (o instanceof java.sql.Date d) {
			return d.toLocalDate();
		}
		if (o instanceof java.util.Date d) {
			return d.toInstant().atOffset(ZoneOffset.UTC).toLocalDate();
		}
		return LocalDate.parse(o.toString());
	}
}
