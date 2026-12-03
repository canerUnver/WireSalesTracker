package com.wiresales.quote;

import com.wiresales.common.ApiException;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerNameNormalizer;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;

/**
 * Filters and sort of the price approval list (BE-18): rep, country, text search and one of five sort keys. Everything
 * runs in SQL, so paging and the total stay correct. Every sort ends with the approval id as a unique tie-breaker.
 */
final class PriceApprovalQuery {

	static final Set<String> SORT_KEYS = Set.of("createdAt", "total", "tons", "maxDiscount", "decidedAt");

	/** Turkish letters (both cases) to their ASCII base letter, so the reason text can be searched without them. */
	private static final String TR_FROM = "ÇĞİÖŞÜçğıöşü";
	private static final String TR_TO = "cgiosucgiosu";

	private PriceApprovalQuery() {
	}

	/** A validated sort: key and direction. */
	record ApprovalSort(String key, boolean desc) {
	}

	/**
	 * Parses {@code key} or {@code key,asc|desc}. Without a value the default applies: PENDING oldest request first, the
	 * decided tabs newest decision first, an unfiltered list newest request first (as before). A key without a
	 * direction sorts ascending.
	 * @throws ApiException 400 VALIDATION_ERROR for an unknown key or direction
	 */
	static ApprovalSort parseSort(String sort, PriceApproval.Status status) {
		if (sort == null || sort.isBlank()) {
			if (status == PriceApproval.Status.PENDING) {
				return new ApprovalSort("createdAt", false);
			}
			return status == null ? new ApprovalSort("createdAt", true) : new ApprovalSort("decidedAt", true);
		}
		String[] parts = sort.trim().split(",", -1);
		String key = parts[0].trim();
		if (parts.length > 2 || !SORT_KEYS.contains(key)) {
			throw ApiException.validation("sort", "Geçersiz sıralama. İzin verilen alanlar: " + SORT_KEYS.stream().sorted().toList()
					+ "; örnek: createdAt,asc");
		}
		boolean desc = false;
		if (parts.length == 2) {
			desc = switch (parts[1].trim().toLowerCase(Locale.ROOT)) {
				case "asc" -> false;
				case "desc" -> true;
				default -> throw ApiException.validation("sort", "Geçersiz sıralama yönü; asc veya desc olmalıdır.");
			};
		}
		return new ApprovalSort(key, desc);
	}

	/** Two letters; upper-cased. @throws ApiException 400 VALIDATION_ERROR otherwise */
	static String parseCountry(String country) {
		if (country == null || country.isBlank()) {
			return null;
		}
		String c = country.trim().toUpperCase(Locale.ROOT);
		if (!c.matches("[A-Z]{2}")) {
			throw ApiException.validation("country", "Ülke kodu iki harften oluşmalıdır (örn. DE).");
		}
		return c;
	}

	/** Trimmed search text or null; at most 100 characters. */
	static String parseText(String q) {
		if (q == null || q.isBlank()) {
			return null;
		}
		String t = q.trim();
		if (t.length() > 100) {
			throw ApiException.validation("q", "Arama metni en fazla 100 karakter olabilir.");
		}
		return t;
	}

	/**
	 * One specification for the filters and the order. The quote and its customer are joined as extra roots (every
	 * approval has exactly one quote and every quote one customer, so the count stays correct).
	 */
	static Specification<PriceApproval> of(PriceApproval.Status status, UUID quoteId, UUID repId, UUID onlyRep,
			String country, String text, ApprovalSort sort) {
		return (root, query, cb) -> {
			Root<Quote> q = query.from(Quote.class);
			Root<Customer> c = query.from(Customer.class);
			List<Predicate> where = new ArrayList<>();
			where.add(cb.equal(q.get("id"), root.get("quoteId")));
			where.add(cb.equal(c.get("id"), q.get("customerId")));
			if (status != null) {
				where.add(cb.equal(root.get("status"), status));
			}
			if (quoteId != null) {
				where.add(cb.equal(root.get("quoteId"), quoteId));
			}
			if (onlyRep != null) {
				where.add(cb.equal(root.get("requestedBy"), onlyRep));
			}
			if (repId != null) {
				where.add(cb.equal(root.get("requestedBy"), repId));
			}
			if (country != null) {
				where.add(cb.equal(c.get("countryCode"), country));
			}
			if (text != null) {
				where.add(search(cb, root, q, c, text));
			}
			if (query.getResultType() != Long.class && query.getResultType() != long.class) {
				query.orderBy(orders(cb, query.subquery(BigDecimal.class), root, q, sort));
			}
			return cb.and(where.toArray(new Predicate[0]));
		};
	}

	/**
	 * Quote number, customer name (the same normalized key as the customer search) or the reason contains the text,
	 * ignoring case and Turkish letters. LIKE wildcards in the text are literal.
	 */
	private static Predicate search(CriteriaBuilder cb, Root<PriceApproval> a, Root<Quote> q, Root<Customer> c, String text) {
		List<Predicate> any = new ArrayList<>();
		any.add(cb.like(cb.lower(q.<String>get("quoteNo")), like(text.toLowerCase(Locale.ROOT)), '\\'));
		String key = CustomerNameNormalizer.searchKey(text);
		if (!key.isEmpty()) {
			any.add(cb.like(c.<String>get("normalizedName"), like(key), '\\'));
		}
		Expression<String> folded = cb.lower(cb.function("translate", String.class, a.<String>get("reason"),
				cb.literal(TR_FROM), cb.literal(TR_TO)));
		any.add(cb.like(folded, like(fold(text)), '\\'));
		return cb.or(any.toArray(new Predicate[0]));
	}

	static String fold(String text) {
		StringBuilder sb = new StringBuilder(text.length());
		for (char ch : text.toCharArray()) {
			int i = TR_FROM.indexOf(ch);
			sb.append(i >= 0 ? TR_TO.charAt(i) : ch);
		}
		return sb.toString().toLowerCase(Locale.ROOT);
	}

	private static String like(String s) {
		return "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}

	private static List<Order> orders(CriteriaBuilder cb, Subquery<BigDecimal> maxDiscount, Root<PriceApproval> a,
			Root<Quote> q, ApprovalSort sort) {
		List<Order> orders = new ArrayList<>();
		switch (sort.key()) {
			case "createdAt" -> orders.add(order(cb, a.get("createdAt"), sort.desc()));
			case "decidedAt" -> orders.add(order(cb, a.get("decidedAt"), sort.desc()));
			// Money is never compared across currencies: currency first, then the amount.
			case "total" -> {
				orders.add(order(cb, q.get("currency"), sort.desc()));
				orders.add(order(cb, q.get("quoteTotal"), sort.desc()));
			}
			// Equal tons: complete quotes before the ones whose tons are only a lower bound.
			case "tons" -> {
				orders.add(order(cb, q.get("totalTons"), sort.desc()));
				orders.add(cb.asc(q.get("tonsIncomplete")));
			}
			default -> {
				Root<PriceApprovalLine> l = maxDiscount.from(PriceApprovalLine.class);
				maxDiscount.select(cb.max(l.<BigDecimal>get("discountPct"))).where(cb.equal(l.get("approvalId"), a.get("id")));
				orders.add(order(cb, maxDiscount, sort.desc()));
			}
		}
		orders.add(cb.asc(a.get("id")));
		return orders;
	}

	private static Order order(CriteriaBuilder cb, Expression<?> expr, boolean desc) {
		return desc ? cb.desc(expr, Nulls.LAST) : cb.asc(expr, Nulls.LAST);
	}
}
