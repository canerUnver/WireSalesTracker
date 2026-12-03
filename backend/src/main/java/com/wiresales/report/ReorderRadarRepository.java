package com.wiresales.report;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Native queries of R30: wins per customer (not cancelled orders), won tons by category, quote activity. */
@Repository
public class ReorderRadarRepository {

	public record WinRow(UUID customerId, String customer, String country, String segment, UUID ownerId, String rep,
			LocalDate wonAt, BigDecimal tons) {
	}

	public record CategoryTons(UUID customerId, String category, BigDecimal tons) {
	}

	public record QuoteActivity(UUID customerId, boolean open, LocalDate lastQuoteAt) {
	}

	private final EntityManager em;

	public ReorderRadarRepository(EntityManager em) {
		this.em = em;
	}

	private static String where(UUID ownerId, String country, String segment, String category) {
		StringBuilder sb = new StringBuilder(" where q.status = 'WON' and coalesce(q.order_status, '') <> 'CANCELLED'");
		if (ownerId != null) {
			sb.append(" and c.owner_id = :ownerId");
		}
		if (country != null) {
			sb.append(" and c.country_code = :country");
		}
		if (segment != null) {
			sb.append(" and c.segment = :segment");
		}
		if (category != null) {
			sb.append(" and exists (select 1 from quote_line fl where fl.quote_id = q.id and fl.product_category = :category)");
		}
		return sb.toString();
	}

	private Query query(String sql, UUID ownerId, String country, String segment, String category) {
		Query q = em.createNativeQuery(sql);
		Map<String, Object> p = new HashMap<>();
		p.put("ownerId", ownerId);
		p.put("country", country);
		p.put("segment", segment);
		p.put("category", category);
		for (String key : p.keySet()) {
			if (sql.contains(":" + key)) {
				q.setParameter(key, p.get(key));
			}
		}
		return q;
	}

	@SuppressWarnings("unchecked")
	public List<WinRow> wins(UUID ownerId, String country, String segment, String category) {
		String sql = "select c.id, c.name, c.country_code, c.segment, c.owner_id, u.full_name, q.won_at, q.won_total_tons "
				+ "from quote q join customer c on c.id = q.customer_id join app_user u on u.id = c.owner_id"
				+ where(ownerId, country, segment, category) + " order by c.id, q.won_at, q.id";
		return ((List<Object[]>) query(sql, ownerId, country, segment, category).getResultList()).stream()
				.map(r -> new WinRow((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], (UUID) r[4], (String) r[5],
						date(r[6]), r[7] == null ? BigDecimal.ZERO : new BigDecimal(r[7].toString())))
				.toList();
	}

	@SuppressWarnings("unchecked")
	public List<CategoryTons> categoryTons(UUID ownerId, String country, String segment, String category) {
		String sql = "select c.id, l.product_category, coalesce(sum(l.won_tons), 0) from quote q "
				+ "join customer c on c.id = q.customer_id join quote_line l on l.quote_id = q.id"
				+ where(ownerId, country, segment, category) + " group by 1, 2";
		return ((List<Object[]>) query(sql, ownerId, country, segment, category).getResultList()).stream()
				.map(r -> new CategoryTons((UUID) r[0], (String) r[1], new BigDecimal(r[2].toString()))).toList();
	}

	@SuppressWarnings("unchecked")
	public List<QuoteActivity> activity() {
		String sql = "select q.customer_id, bool_or(q.status in ('DRAFT', 'SENT', 'NEGOTIATING')), "
				+ "max(coalesce(q.sent_at, cast(q.created_at at time zone 'Europe/Istanbul' as date))) from quote q "
				+ "where q.status <> 'SUPERSEDED' group by 1";
		return ((List<Object[]>) em.createNativeQuery(sql).getResultList()).stream()
				.map(r -> new QuoteActivity((UUID) r[0], (Boolean) r[1], date(r[2]))).toList();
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
		return LocalDate.parse(o.toString());
	}
}
