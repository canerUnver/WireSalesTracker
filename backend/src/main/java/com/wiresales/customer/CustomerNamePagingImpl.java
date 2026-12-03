package com.wiresales.customer;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Native implementation of {@link CustomerNamePaging}; picked up by Spring Data through the "Impl" suffix. */
class CustomerNamePagingImpl implements CustomerNamePaging {

	/** LIKE escape character (not a backslash, which native-query parsers treat specially). */
	private static final char ESCAPE = '!';

	/**
	 * Per-customer quote statistics. Open = DRAFT, SENT, NEGOTIATING; last quote = latest sentAt of a non-superseded
	 * quote; last won = latest wonAt; the 12-month tons count WON quotes with wonAt on or after :since.
	 */
	private static final String STATS = "select q.customer_id, "
			+ "count(*) filter (where q.status in ('DRAFT','SENT','NEGOTIATING')) as open_cnt, "
			+ "max(q.sent_at) filter (where q.status <> 'SUPERSEDED') as last_quote_at, "
			+ "max(q.won_at) filter (where q.status = 'WON') as last_won_at, "
			+ "coalesce(sum(q.won_total_tons) filter (where q.status = 'WON' and q.won_at >= :since), 0) as won_tons, "
			+ "coalesce(bool_or(q.won_tons_incomplete) filter (where q.status = 'WON' and q.won_at >= :since), false) as won_incomplete "
			+ "from quote q";

	@PersistenceContext
	private EntityManager em;

	@Override
	@SuppressWarnings("unchecked")
	public List<UUID> pageIds(Filter f, SortKey sort, boolean desc, LocalDate today, int limit, long offset) {
		String dir = desc ? " desc" : " asc";
		String order = switch (sort) {
			case NAME -> "c.name collate tr_icu" + dir;
			case COUNTRY -> "c.country_code" + dir + ", c.name collate tr_icu";
			case LAST_QUOTE_AT -> "s.last_quote_at" + dir + " nulls last, c.name collate tr_icu";
			case LAST_WON_AT -> "s.last_won_at" + dir + " nulls last, c.name collate tr_icu";
			case OPEN_QUOTE_COUNT -> "coalesce(s.open_cnt, 0)" + dir + ", c.name collate tr_icu";
			case WON_TONS_12M -> "coalesce(s.won_tons, 0)" + dir + ", c.name collate tr_icu";
		};
		boolean stats = needsStats(f, sort);
		String sql = "select c.id from customer c" + (stats ? statsJoin() : "") + where(f) + " order by " + order
				+ ", uuid_java_order(c.id) limit :limit offset :offset";
		Query q = bind(em.createNativeQuery(sql, UUID.class), f, today, stats);
		q.setParameter("limit", limit);
		q.setParameter("offset", offset);
		return q.getResultList();
	}

	@Override
	public long count(Filter f, LocalDate today) {
		boolean stats = needsStats(f, SortKey.NAME);
		Query q = bind(em.createNativeQuery("select count(*) from customer c" + (stats ? statsJoin() : "") + where(f)),
				f, today, stats);
		return ((Number) q.getSingleResult()).longValue();
	}

	@Override
	@SuppressWarnings("unchecked")
	public Map<UUID, Stats> stats(Collection<UUID> ids, LocalDate today) {
		Map<UUID, Stats> result = new HashMap<>();
		if (ids.isEmpty()) {
			return result;
		}
		Query q = em.createNativeQuery(STATS + " where q.customer_id in (:ids) group by q.customer_id");
		q.setParameter("ids", ids);
		q.setParameter("since", today.minusMonths(12));
		for (Object[] r : (List<Object[]>) q.getResultList()) {
			result.put((UUID) r[0], new Stats(((Number) r[1]).intValue(), date(r[2]), date(r[3]), (BigDecimal) r[4],
					(Boolean) r[5]));
		}
		return result;
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<String> countries(UUID ownerId) {
		Query q = em.createNativeQuery("select distinct c.country_code from customer c"
				+ (ownerId == null ? "" : " where c.owner_id = :ownerId") + " order by 1");
		if (ownerId != null) {
			q.setParameter("ownerId", ownerId);
		}
		return q.getResultList();
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<String> segments(UUID ownerId) {
		Query q = em.createNativeQuery("select distinct c.segment from customer c where c.segment is not null"
				+ (ownerId == null ? "" : " and c.owner_id = :ownerId") + " order by 1");
		if (ownerId != null) {
			q.setParameter("ownerId", ownerId);
		}
		return q.getResultList();
	}

	private static LocalDate date(Object o) {
		if (o == null) {
			return null;
		}
		return o instanceof Date d ? d.toLocalDate() : (LocalDate) o;
	}

	private static boolean needsStats(Filter f, SortKey sort) {
		return f.openQuotes() != null || f.lastQuote() != null || (sort != SortKey.NAME && sort != SortKey.COUNTRY);
	}

	private static String statsJoin() {
		return " left join (" + STATS + " group by q.customer_id) s on s.customer_id = c.id";
	}

	private static String where(Filter f) {
		StringBuilder sb = new StringBuilder(" where true");
		if (f.ownerId() != null) {
			sb.append(" and c.owner_id = :ownerId");
		}
		if (f.normalizedKey() != null && !f.normalizedKey().isEmpty()) {
			sb.append(" and c.normalized_name like :pattern escape '").append(ESCAPE).append('\'');
		}
		if (f.countryCode() != null) {
			sb.append(" and c.country_code = :country");
		}
		if (f.segment() != null) {
			sb.append(" and c.segment = :segment");
		}
		if (f.openQuotes() != null) {
			sb.append(f.openQuotes() ? " and coalesce(s.open_cnt, 0) > 0" : " and coalesce(s.open_cnt, 0) = 0");
		}
		if (f.lastQuote() != null) {
			sb.append(switch (f.lastQuote()) {
				case D30 -> " and s.last_quote_at >= cast(:today as date) - 30";
				case D90 -> " and s.last_quote_at >= cast(:today as date) - 90";
				case OVER_180 -> " and s.last_quote_at < cast(:today as date) - 180";
				case NEVER -> " and s.last_quote_at is null";
			});
		}
		return sb.toString();
	}

	private static Query bind(Query q, Filter f, LocalDate today, boolean stats) {
		if (f.ownerId() != null) {
			q.setParameter("ownerId", f.ownerId());
		}
		if (f.normalizedKey() != null && !f.normalizedKey().isEmpty()) {
			q.setParameter("pattern", "%" + f.normalizedKey().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
		}
		if (f.countryCode() != null) {
			q.setParameter("country", f.countryCode());
		}
		if (f.segment() != null) {
			q.setParameter("segment", f.segment());
		}
		if (stats) {
			q.setParameter("since", today.minusMonths(12));
			if (f.lastQuote() != null && f.lastQuote() != LastQuote.NEVER) {
				q.setParameter("today", today);
			}
		}
		return q;
	}
}
