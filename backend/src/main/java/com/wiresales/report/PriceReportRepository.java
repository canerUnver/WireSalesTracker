package com.wiresales.report;

import static com.wiresales.report.SalesReportRepository.OUR_SIDE;
import static com.wiresales.report.SalesReportRepository.REQUOTED;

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
 * Native aggregates of R21 Price discipline (lines checked against the price list when the quote was sent, period on
 * sentAt) and R22 Price map (price per ton of quoted lines by sentAt and of won lines by wonAt). DRAFT, SUPERSEDED and
 * NOT_QUOTED quotes never count.
 */
@Repository
public class PriceReportRepository {

	private static final String SENT_STATUSES = "q.status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED')";
	private static final String DECIDED = "q.status in ('WON', 'LOST', 'EXPIRED') and (q.status = 'WON' or (not "
			+ REQUOTED + " and not " + OUR_SIDE + "))";

	/** One group of R21. {@code key} is a rep id, a category, a country or "ALL". */
	public record DisciplineRow(String key, long lines, BigDecimal medianDiscount, BigDecimal p80Discount,
			long belowApproved, long belowNotRequired, long discountedDecided, long discountedWon,
			long plainDecided, long plainWon, long priceListChanged) {
	}

	/** Price statistics of one R22 group and bucket. */
	public record PriceGroupRow(LocalDate bucket, String category, String country, String currency, String incotermGroup,
			String diameterBand, String coating, long n, BigDecimal median, BigDecimal min, BigDecimal max,
			BigDecimal p25, BigDecimal p75) {
	}

	private final EntityManager em;

	public PriceReportRepository(EntityManager em) {
		this.em = em;
	}

	/** The four groupings of R21, computed together from ONE scan of the lines. */
	public record DisciplineSets(List<DisciplineRow> byRep, List<DisciplineRow> byCategory, List<DisciplineRow> byCountry,
			DisciplineRow all) {
	}

	/**
	 * One scan with GROUPING SETS (rep, category, country, overall) instead of four near-identical scans. The grouping()
	 * bitmask tells which set a row belongs to; the overall row is dropped when no line matched (the old query returned
	 * no row then).
	 */
	public DisciplineSets discipline(LocalDate from, LocalDate to) {
		String disc = "l.discount_pct > 0";
		String plain = "l.discount_pct <= 0";
		String sql = "select grouping(q.owner_id, l.product_category, c.country_code), cast(q.owner_id as text), "
				+ "l.product_category, c.country_code, count(*), percentile_cont(0.5) within group (order by l.discount_pct), "
				+ "percentile_cont(0.8) within group (order by l.discount_pct), "
				+ "count(*) filter (where l.below_floor and l.floor_approval = 'APPROVED'), "
				+ "count(*) filter (where l.below_floor and l.floor_approval = 'NOT_REQUIRED'), "
				+ "count(*) filter (where " + disc + " and " + DECIDED + "), "
				+ "count(*) filter (where " + disc + " and q.status = 'WON'), "
				+ "count(*) filter (where " + plain + " and " + DECIDED + "), "
				+ "count(*) filter (where " + plain + " and q.status = 'WON'), "
				+ "count(distinct q.id) filter (where q.price_list_changed) "
				+ "from quote_line l join quote q on q.id = l.quote_id join customer c on c.id = q.customer_id where "
				+ SENT_STATUSES + " and l.discount_pct is not null and q.sent_at between :from and :to "
				+ "group by grouping sets ((q.owner_id), (l.product_category), (c.country_code), ())";
		Map<String, Object> p = new HashMap<>();
		p.put("from", from);
		p.put("to", to);
		List<DisciplineRow> reps = new ArrayList<>();
		List<DisciplineRow> categories = new ArrayList<>();
		List<DisciplineRow> countries = new ArrayList<>();
		DisciplineRow all = null;
		for (Object[] r : rows(sql, p)) {
			int set = ((Number) r[0]).intValue();
			// grouping(owner, category, country) bits: 0b011 = owner only, 0b101 = category only, 0b110 = country only, 0b111 = ().
			String key = switch (set) {
				case 3 -> (String) r[1];
				case 5 -> (String) r[2];
				case 6 -> (String) r[3];
				default -> "ALL";
			};
			DisciplineRow row = new DisciplineRow(key, num(r[4]), dec(r[5]), dec(r[6]), num(r[7]), num(r[8]), num(r[9]),
					num(r[10]), num(r[11]), num(r[12]), num(r[13]));
			switch (set) {
				case 3 -> reps.add(row);
				case 5 -> categories.add(row);
				case 6 -> countries.add(row);
				default -> all = row.lines() == 0 ? null : row;
			}
		}
		return new DisciplineSets(reps, categories, countries, all);
	}

	/**
	 * Price statistics per bucket and group. {@code won}: won lines by wonAt (won_price_per_ton), else quoted lines by
	 * sentAt (price_per_ton). {@code ownerId} null = all reps.
	 */
	public List<PriceGroupRow> priceGroups(boolean won, Granularity unit, LocalDate from, LocalDate to, UUID ownerId) {
		String dateCol = won ? "q.won_at" : "q.sent_at";
		String price = won ? "l.won_price_per_ton" : "l.price_per_ton";
		String status = won ? "q.status = 'WON'" : SENT_STATUSES;
		String band = "case when l.diameter_mm is null then 'UNKNOWN' when l.diameter_mm < 1.6 then '<1.6' "
				+ "when l.diameter_mm < 3.0 then '1.6-2.99' else '>=3.0' end";
		String sql = "select cast(date_trunc('" + unit.sqlUnit() + "', cast(" + dateCol + " as timestamp)) as date), "
				+ "l.product_category, c.country_code, q.currency, "
				+ "case when q.freight_included then 'FREIGHT_INCLUDED' else 'FREIGHT_EXCLUDED' end, " + band
				+ ", coalesce(l.coating, 'NONE'), count(*), percentile_cont(0.5) within group (order by " + price + "), "
				+ "min(" + price + "), max(" + price + "), percentile_cont(0.25) within group (order by " + price + "), "
				+ "percentile_cont(0.75) within group (order by " + price + ") "
				+ "from quote_line l join quote q on q.id = l.quote_id join customer c on c.id = q.customer_id where "
				+ status + " and " + price + " is not null and " + dateCol + " between :from and :to"
				+ (ownerId == null ? "" : " and q.owner_id = :ownerId") + " group by 1, 2, 3, 4, 5, 6, 7";
		Map<String, Object> p = new HashMap<>();
		p.put("from", from);
		p.put("to", to);
		if (ownerId != null) {
			p.put("ownerId", ownerId);
		}
		return rows(sql, p).stream().map(r -> new PriceGroupRow(date(r[0]), (String) r[1], (String) r[2], (String) r[3],
				(String) r[4], (String) r[5], (String) r[6], num(r[7]), dec(r[8]), dec(r[9]), dec(r[10]), dec(r[11]),
				dec(r[12]))).toList();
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
		if (o == null) {
			return null;
		}
		return o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
	}

	private static LocalDate date(Object o) {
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
