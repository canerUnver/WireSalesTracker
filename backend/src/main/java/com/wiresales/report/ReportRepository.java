package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Aggregate queries for reports. Everything is computed in PostgreSQL (GROUP BY); no entities are loaded. */
@Repository
public class ReportRepository {

	/** Optional filters shared by report queries; null = not filtered. Applied to the quote aliased as q. */
	public record QuoteFilter(UUID ownerId, Currency currency, String countryCode, ProductCategory category) {

		/** JPQL conditions (each starts with " and "). A quote matches a category if it has at least one line in it. */
		String clause() {
			StringBuilder sb = new StringBuilder();
			if (ownerId != null) {
				sb.append(" and q.ownerId = :ownerId");
			}
			if (currency != null) {
				sb.append(" and q.currency = :currency");
			}
			if (countryCode != null) {
				sb.append(" and q.customerId in (select c.id from Customer c where c.countryCode = :countryCode)");
			}
			if (category != null) {
				sb.append(" and exists (select 1 from QuoteLine fl where fl.quote = q and fl.productCategory = :category)");
			}
			return sb.toString();
		}

		void bind(Query query) {
			if (ownerId != null) {
				query.setParameter("ownerId", ownerId);
			}
			if (currency != null) {
				query.setParameter("currency", currency);
			}
			if (countryCode != null) {
				query.setParameter("countryCode", countryCode);
			}
			if (category != null) {
				query.setParameter("category", category);
			}
		}
	}

	/** Per (status, currency): quote count, value, known tons and quotes with incomplete tons. */
	public record StatusCurrencyRow(QuoteStatus status, Currency currency, long quotes, BigDecimal value, BigDecimal tons,
			long incompleteQuotes) {
	}

	public record DateCounts(long expiringSoon, long followUpOverdue, long freightExpired, long age0to3, long age4to7,
			long age8to14, long age15to30, long age30plus) {
	}

	public record CategoryRow(ProductCategory category, BigDecimal tons, long lines, long unknownLines) {
	}

	private final EntityManager em;

	public ReportRepository(EntityManager em) {
		this.em = em;
	}

	public List<StatusCurrencyRow> openByStatusAndCurrency(QuoteFilter f, Collection<QuoteStatus> statuses) {
		Query query = em.createQuery("select q.status, q.currency, count(q), sum(q.quoteTotal), sum(q.totalTons), "
				+ "count(case when q.tonsIncomplete = true then 1 end) from Quote q where q.status in :statuses"
				+ f.clause() + " group by q.status, q.currency");
		query.setParameter("statuses", statuses);
		f.bind(query);
		return rows(query).stream().map(r -> new StatusCurrencyRow((QuoteStatus) r[0], (Currency) r[1],
				((Number) r[2]).longValue(), (BigDecimal) r[3], (BigDecimal) r[4], ((Number) r[5]).longValue())).toList();
	}

	public DateCounts dateCounts(QuoteFilter f, Collection<QuoteStatus> statuses, LocalDate today) {
		Query query = em.createQuery("select "
				+ "count(case when q.validUntil between :today and :soon then 1 end), "
				+ "count(case when q.nextFollowUpDate < :today then 1 end), "
				+ "count(case when q.freightValidUntil < :today then 1 end), "
				+ "count(case when q.sentAt between :d3 and :today then 1 end), "
				+ "count(case when q.sentAt between :d7 and :d4 then 1 end), "
				+ "count(case when q.sentAt between :d14 and :d8 then 1 end), "
				+ "count(case when q.sentAt between :d30 and :d15 then 1 end), "
				+ "count(case when q.sentAt < :d30 then 1 end) "
				+ "from Quote q where q.status in :statuses" + f.clause());
		query.setParameter("statuses", statuses);
		query.setParameter("today", today);
		query.setParameter("soon", today.plusDays(3));
		// Age = today - sentAt, so age 4 means sentAt = today - 4. 30+ means 31 days or more.
		query.setParameter("d3", today.minusDays(3));
		query.setParameter("d4", today.minusDays(4));
		query.setParameter("d7", today.minusDays(7));
		query.setParameter("d8", today.minusDays(8));
		query.setParameter("d14", today.minusDays(14));
		query.setParameter("d15", today.minusDays(15));
		query.setParameter("d30", today.minusDays(30));
		f.bind(query);
		Object[] r = (Object[]) query.getSingleResult();
		return new DateCounts(n(r[0]), n(r[1]), n(r[2]), n(r[3]), n(r[4]), n(r[5]), n(r[6]), n(r[7]));
	}

	public long countByStatus(QuoteFilter f, QuoteStatus status) {
		Query query = em.createQuery("select count(q) from Quote q where q.status = :status" + f.clause());
		query.setParameter("status", status);
		f.bind(query);
		return n(query.getSingleResult());
	}

	/** Per product category over all lines of the matching quotes (a category filter selects quotes, not lines). */
	public List<CategoryRow> tonsByCategory(QuoteFilter f, Collection<QuoteStatus> statuses) {
		Query query = em.createQuery("select l.productCategory, sum(l.estimatedTons), count(l), "
				+ "count(case when l.tonsUnknown = true then 1 end) from QuoteLine l join l.quote q "
				+ "where q.status in :statuses" + f.clause() + " group by l.productCategory");
		query.setParameter("statuses", statuses);
		f.bind(query);
		return rows(query).stream().map(r -> new CategoryRow((ProductCategory) r[0], (BigDecimal) r[1],
				((Number) r[2]).longValue(), ((Number) r[3]).longValue())).toList();
	}

	@SuppressWarnings("unchecked")
	private static List<Object[]> rows(Query query) {
		return query.getResultList();
	}

	private static long n(Object o) {
		return o == null ? 0 : ((Number) o).longValue();
	}
}
