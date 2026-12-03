package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decision facts for the approval list (BE-18) that come from other quotes of the same customer: the tons won in the
 * last 12 months and, per product family (= product category), the last won price per ton with its date. Prices are
 * per ton in their own currency and are never converted.
 */
@Component
class ApprovalInsights {

	record WonTons(BigDecimal tons, boolean incomplete) {
	}

	record LastWon(UUID customerId, ProductCategory category, String quoteNo, LocalDate wonAt, BigDecimal pricePerTon,
			Currency currency) {
	}

	private final EntityManager em;

	ApprovalInsights(EntityManager em) {
		this.em = em;
	}

	/** Won tons per customer in the 12 months up to and including {@code today}; customers without a win are absent. */
	@Transactional(readOnly = true)
	Map<UUID, WonTons> wonTons12m(Collection<UUID> customerIds, LocalDate today) {
		Map<UUID, WonTons> out = new HashMap<>();
		if (customerIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createQuery("select q.customerId, coalesce(sum(q.wonTotalTons), 0), "
				+ "count(case when q.wonTonsIncomplete = true then 1 end) from Quote q where q.customerId in :ids "
				+ "and q.status = com.wiresales.quote.QuoteEnums.QuoteStatus.WON and q.wonAt > :from and q.wonAt <= :to "
				+ "group by q.customerId", Object[].class)
				.setParameter("ids", customerIds).setParameter("from", today.minusMonths(12)).setParameter("to", today)
				.getResultList();
		for (Object[] r : rows) {
			out.put((UUID) r[0], new WonTons((BigDecimal) r[1], ((Number) r[2]).longValue() > 0));
		}
		return out;
	}

	/** Product category of each line, keyed by quote id and line number. */
	@Transactional(readOnly = true)
	Map<UUID, Map<Integer, ProductCategory>> categories(Collection<UUID> quoteIds) {
		Map<UUID, Map<Integer, ProductCategory>> out = new HashMap<>();
		if (quoteIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createQuery("select l.quote.id, l.lineNo, l.productCategory from QuoteLine l "
				+ "where l.quote.id in :ids", Object[].class).setParameter("ids", quoteIds).getResultList();
		for (Object[] r : rows) {
			out.computeIfAbsent((UUID) r[0], k -> new HashMap<>()).put((Integer) r[1], (ProductCategory) r[2]);
		}
		return out;
	}

	/**
	 * Won lines (a won price per ton exists) of the customers in the given product categories, newest win first.
	 * The caller picks the first one that is not its own quote and not later than its request.
	 */
	@Transactional(readOnly = true)
	List<LastWon> wonLines(Collection<UUID> customerIds, Set<ProductCategory> categories) {
		if (customerIds.isEmpty() || categories.isEmpty()) {
			return List.of();
		}
		List<Object[]> rows = em.createQuery("select q.customerId, l.productCategory, q.quoteNo, q.wonAt, l.wonPricePerTon, "
				+ "q.currency from QuoteLine l join l.quote q where q.customerId in :ids "
				+ "and q.status = com.wiresales.quote.QuoteEnums.QuoteStatus.WON and l.wonPricePerTon is not null "
				+ "and l.wonQuantity > 0 and l.productCategory in :cats and q.wonAt is not null "
				+ "order by q.wonAt desc, q.id desc, l.lineNo", Object[].class)
				.setParameter("ids", customerIds).setParameter("cats", categories).getResultList();
		List<LastWon> out = new ArrayList<>(rows.size());
		for (Object[] r : rows) {
			out.add(new LastWon((UUID) r[0], (ProductCategory) r[1], (String) r[2], (LocalDate) r[3], (BigDecimal) r[4],
					(Currency) r[5]));
		}
		return out;
	}
}
