package com.wiresales.report;

import static com.wiresales.report.SalesReportRepository.OUR_SIDE;
import static com.wiresales.report.SalesReportRepository.REQUOTED;

import com.wiresales.common.BusinessClock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/**
 * Native aggregates of R18 Inquiry response and R19 Lead source. The period of R18 is the inquiry date
 * ({@code inquiry_received_at}); a quote chain (revisions) counts once, at its latest live revision, and its time to
 * quote runs from the inquiry to the first {@code sent_at} of any revision. DRAFT, SUPERSEDED and NOT_QUOTED quotes
 * never count as sent.
 */
@Repository
public class InquiryReportRepository {

	private static final String SENT_STATUSES = "q.status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED')";
	private static final String SENT_DATE = "q.sent_at";

	/** Answered inquiries: n, median business days, answered within 1 and within 2 business days. */
	public record ResponseRow(LocalDate bucket, UUID ownerId, long n, BigDecimal median, long within1, long within2) {
	}

	public record DraftAgeRow(UUID ownerId, long days0to1, long days2to3, long days4plus) {
	}

	/** Count and known tons per key (reason, category or country) and owner. */
	public record KeyRow(UUID ownerId, String key, long count, BigDecimal tons, long incomplete) {
	}

	/** Decided quotes (won / lost / expired) per time-to-quote bucket 0-1, 2-3, 4+. */
	public record DecidedBucketRow(UUID ownerId, String bucket, long won, long lost, long expired) {
	}

	public record SourceCount(LocalDate bucket, String source, String detail, long count) {
	}

	public record SourceWonRow(LocalDate bucket, String source, String detail, String currency, long count,
			BigDecimal tons, long incomplete, BigDecimal value) {
	}

	public record SourceDecidedRow(LocalDate bucket, String source, String detail, long won, long lost, long expired) {
	}

	private final EntityManager em;

	public InquiryReportRepository(EntityManager em) {
		this.em = em;
	}

	// ------------------------------------------------------------------------- R18

	/**
	 * Everything R18 needs from the answered quotes, from ONE scan: {@code perRep}, {@code overall} (one row, n = 0 when
	 * nothing was answered) and {@code buckets} are the response-time figures; {@code decided} counts the decided quotes
	 * per time-to-quote bucket and owner.
	 */
	public record ResponseData(List<ResponseRow> perRep, ResponseRow overall, List<ResponseRow> buckets,
			List<DecidedBucketRow> decided) {
	}

	/**
	 * The answered quotes (SENT.. statuses, inquiry date in the period) with their time to quote {@code bd}: Mon-Fri days
	 * from the inquiry to the first {@code sent_at} of the quote number (0 when answered the same day or before). The
	 * first sent date of every quote number is computed once (hash join over an index-only scan) instead of one lookup
	 * per quote and per report variant; the CTE is read by both selects below.
	 * <p>
	 * Response times use GROUPING SETS (owner), (bucket), () and are tagged by {@code grouping(owner, bucket)}: 1 = per
	 * owner, 2 = per bucket, 3 = overall. Decided rows (kind 'D') follow the R1 rule: no re-quoted, no our-side quote.
	 */
	public ResponseData responseData(Granularity unit, LocalDate from, LocalDate to, UUID ownerId) {
		Map<String, Object> p = period(from, to, ownerId);
		String sql = "with answered as materialized (select q.id, q.owner_id, q.status, q.lost_reason, "
				+ bucket(unit, "q.inquiry_received_at") + " as bucket, "
				+ "business_days_between(q.inquiry_received_at, fs.first_sent) as bd from quote q join ("
				+ "select quote_no, min(sent_at) as first_sent from quote where sent_at is not null group by quote_no) fs "
				+ "on fs.quote_no = q.quote_no where " + SENT_STATUSES
				+ " and q.inquiry_received_at between :from and :to" + owner(ownerId) + ") "
				+ "select 'R' as kind, grouping(q.owner_id, q.bucket) as g, q.bucket, q.owner_id, cast(null as text) as label, "
				+ "count(*) as n, percentile_cont(0.5) within group (order by q.bd) as median, "
				+ "count(*) filter (where q.bd <= 1) as w1, count(*) filter (where q.bd <= 2) as w2, "
				+ "cast(0 as bigint) as won, cast(0 as bigint) as lost, cast(0 as bigint) as expired "
				+ "from answered q group by grouping sets ((q.owner_id), (q.bucket), ()) "
				+ "union all select 'D', 0, cast(null as date), q.owner_id, "
				+ "case when q.bd <= 1 then '0-1' when q.bd <= 3 then '2-3' else '4+' end, cast(0 as bigint), "
				+ "cast(null as double precision), cast(0 as bigint), cast(0 as bigint), "
				+ "count(*) filter (where q.status = 'WON'), count(*) filter (where q.status = 'LOST'), "
				+ "count(*) filter (where q.status = 'EXPIRED') from answered q "
				+ "where q.status in ('WON', 'LOST', 'EXPIRED') and (q.status = 'WON' or (not " + REQUOTED + " and not "
				+ OUR_SIDE + ")) group by 4, 5";
		List<ResponseRow> perRep = new ArrayList<>();
		List<ResponseRow> buckets = new ArrayList<>();
		List<DecidedBucketRow> decided = new ArrayList<>();
		ResponseRow overall = null;
		for (Object[] r : rows(sql, p)) {
			if ("D".equals(r[0])) {
				decided.add(new DecidedBucketRow((UUID) r[3], (String) r[4], num(r[9]), num(r[10]), num(r[11])));
				continue;
			}
			ResponseRow row = new ResponseRow(date(r[2]), (UUID) r[3], num(r[5]), decOrNull(r[6]), num(r[7]), num(r[8]));
			switch (((Number) r[1]).intValue()) {
				case 1 -> perRep.add(row);
				case 2 -> buckets.add(row);
				default -> overall = row;
			}
		}
		return new ResponseData(perRep, overall, buckets, decided);
	}

	/** Snapshot: open drafts by age in business days since the inquiry. */
	public List<DraftAgeRow> openDrafts(LocalDate today, UUID ownerId) {
		Map<String, Object> p = new HashMap<>();
		p.put("today", today);
		if (ownerId != null) {
			p.put("ownerId", ownerId);
		}
		String age = "business_days_between(q.inquiry_received_at, cast(:today as date))";
		String sql = "select d.owner_id, count(*) filter (where d.bd <= 1), count(*) filter (where d.bd between 2 and 3), "
				+ "count(*) filter (where d.bd >= 4) from (select q.owner_id, " + age + " as bd from quote q "
				+ "where q.status = 'DRAFT'" + owner(ownerId) + ") d group by 1";
		return rows(sql, p).stream().map(r -> new DraftAgeRow((UUID) r[0], num(r[1]), num(r[2]), num(r[3]))).toList();
	}

	/** NOT_QUOTED quotes of the period by reason (key = reason). */
	public List<KeyRow> notQuotedByReason(LocalDate from, LocalDate to, UUID ownerId) {
		return notQuoted("q.not_quoted_reason", "", true, from, to, ownerId);
	}

	/** By product category, from line-level tons (a quote with two categories counts in both). */
	public List<KeyRow> notQuotedByCategory(LocalDate from, LocalDate to, UUID ownerId) {
		return notQuoted("l.product_category", " join quote_line l on l.quote_id = q.id", false, from, to, ownerId);
	}

	public List<KeyRow> notQuotedByCountry(LocalDate from, LocalDate to, UUID ownerId) {
		return notQuoted("c.country_code", " join customer c on c.id = q.customer_id", true, from, to, ownerId);
	}

	private List<KeyRow> notQuoted(String key, String join, boolean quoteTons, LocalDate from, LocalDate to, UUID ownerId) {
		Map<String, Object> p = period(from, to, ownerId);
		String tons = quoteTons ? "coalesce(sum(q.total_tons), 0), count(*) filter (where q.tons_incomplete)"
				: "coalesce(sum(l.estimated_tons), 0), count(*) filter (where l.tons_unknown)";
		String count = quoteTons ? "count(*)" : "count(distinct q.id)";
		String sql = "select q.owner_id, " + key + ", " + count + ", " + tons + " from quote q" + join
				+ " where q.status = 'NOT_QUOTED' and q.inquiry_received_at between :from and :to" + owner(ownerId)
				+ " group by 1, 2";
		return rows(sql, p).stream().map(r -> new KeyRow((UUID) r[0], (String) r[1], num(r[2]), dec(r[3]), num(r[4])))
				.toList();
	}

	// ------------------------------------------------------------------------- R19

	public List<SourceCount> newLeads(Granularity unit, LocalDate from, LocalDate to) {
		String created = "cast(l.created_at at time zone 'Europe/Istanbul' as date)";
		String sql = "select " + bucket(unit, created) + ", l.source, l.source_detail, count(*) from lead l where "
				+ "l.created_at >= :fromTs and l.created_at < :toTs group by 1, 2, 3";
		Map<String, Object> p = new HashMap<>();
		p.put("fromTs", from.atStartOfDay(BusinessClock.ZONE).toInstant());
		p.put("toTs", to.plusDays(1).atStartOfDay(BusinessClock.ZONE).toInstant());
		return rows(sql, p).stream()
				.map(r -> new SourceCount(date(r[0]), (String) r[1], (String) r[2], num(r[3]))).toList();
	}

	public List<SourceCount> convertedLeads(Granularity unit, LocalDate from, LocalDate to) {
		String sql = "select " + bucket(unit, "l.converted_at") + ", l.source, l.source_detail, count(*) from lead l "
				+ "where l.status = 'CONVERTED' and l.converted_at between :from and :to group by 1, 2, 3";
		return rows(sql, period(from, to, null)).stream()
				.map(r -> new SourceCount(date(r[0]), (String) r[1], (String) r[2], num(r[3]))).toList();
	}

	public List<SourceCount> quotesSent(Granularity unit, LocalDate from, LocalDate to) {
		String sql = "select " + bucket(unit, SENT_DATE) + ", q.source, q.source_detail, count(*) from quote q where "
				+ SENT_STATUSES + " and q.sent_at between :from and :to group by 1, 2, 3";
		return rows(sql, period(from, to, null)).stream()
				.map(r -> new SourceCount(date(r[0]), (String) r[1], (String) r[2], num(r[3]))).toList();
	}

	public List<SourceWonRow> won(Granularity unit, LocalDate from, LocalDate to) {
		String sql = "select " + bucket(unit, "q.won_at") + ", q.source, q.source_detail, q.currency, count(*), "
				+ "coalesce(sum(q.won_total_tons), 0), count(*) filter (where coalesce(q.won_tons_incomplete, false)), "
				+ "coalesce(sum(q.won_total), 0) from quote q where q.status = 'WON' and q.won_at between :from and :to "
				+ "group by 1, 2, 3, 4";
		return rows(sql, period(from, to, null)).stream().map(r -> new SourceWonRow(date(r[0]), (String) r[1],
				(String) r[2], (String) r[3], num(r[4]), dec(r[5]), num(r[6]), dec(r[7]))).toList();
	}

	/** Win-rate inputs per source: WON by won_at, LOST/EXPIRED by missed_at without re-quoted and our-side ones. */
	public List<SourceDecidedRow> decided(Granularity unit, LocalDate from, LocalDate to) {
		String sql = "select bucket, source, source_detail, count(*) filter (where kind = 'W'), "
				+ "count(*) filter (where kind = 'L'), count(*) filter (where kind = 'E') from ("
				+ "select " + bucket(unit, "q.won_at") + " as bucket, q.source, q.source_detail, 'W' as kind from quote q "
				+ "where q.status = 'WON' and q.won_at between :from and :to union all select "
				+ bucket(unit, "q.missed_at") + ", q.source, q.source_detail, "
				+ "case when q.status = 'EXPIRED' then 'E' else 'L' end from quote q where q.status in ('LOST', 'EXPIRED') "
				+ "and q.missed_at between :from and :to and not " + REQUOTED + " and not " + OUR_SIDE
				+ ") d group by 1, 2, 3";
		return rows(sql, period(from, to, null)).stream().map(r -> new SourceDecidedRow(date(r[0]), (String) r[1],
				(String) r[2], num(r[3]), num(r[4]), num(r[5]))).toList();
	}

	// ------------------------------------------------------------------ plumbing

	private static String owner(UUID ownerId) {
		return ownerId == null ? "" : " and q.owner_id = :ownerId";
	}

	private static String bucket(Granularity unit, String dateExpr) {
		return unit == null ? "cast(null as date)"
				: "cast(date_trunc('" + unit.sqlUnit() + "', cast(" + dateExpr + " as timestamp)) as date)";
	}

	private static Map<String, Object> period(LocalDate from, LocalDate to, UUID ownerId) {
		Map<String, Object> p = new HashMap<>();
		p.put("from", from);
		p.put("to", to);
		if (ownerId != null) {
			p.put("ownerId", ownerId);
		}
		return p;
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> rows(String sql, Map<String, Object> params) {
		Query q = em.createNativeQuery(sql);
		params.forEach(q::setParameter);
		return q.getResultList();
	}

	private static long num(Object o) {
		return o == null ? 0 : ((Number) o).longValue();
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
