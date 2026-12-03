package com.wiresales.quote;

import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerService;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The "last prices" panel of a quote form (P18): the last 3 quoted, won and target prices per ton of a customer and
 * category, plus the country median of the last 90 days. A rep sees own quotes only (the customer must be visible),
 * but the country median is computed over all reps and shows no individual quote.
 */
@Service
public class PriceHistoryService {

	static final int MEDIAN_DAYS = 90;
	private static final String SENT = "q.status in ('SENT', 'NEGOTIATING', 'WON', 'LOST', 'EXPIRED')";

	/** One earlier price per ton. {@code date} is sentAt (quoted), wonAt (won) or the follow-up day (target). */
	public record PricePoint(String quoteNo, int revisionNo, LocalDate date, String currency, String incoterm,
			String pricePerTon) {
	}

	/** Median quoted price per ton in the customer's country; one entry per currency and Incoterm group. */
	public record CountryMedian(String currency, String incotermGroup, String medianPricePerTon, int n) {
	}

	public record PriceHistory(UUID customerId, ProductCategory category, List<PricePoint> quoted, List<PricePoint> won,
			List<PricePoint> target, int medianWindowDays, List<CountryMedian> countryMedians) {
	}

	private final EntityManager em;
	private final CustomerService customers;
	private final OwnershipGuard guard;
	private final BusinessClock clock;

	public PriceHistoryService(EntityManager em, CustomerService customers, OwnershipGuard guard, BusinessClock clock) {
		this.em = em;
		this.customers = customers;
		this.guard = guard;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public PriceHistory history(UUID customerId, ProductCategory category) {
		Customer customer = customers.requireVisible(customerId);
		UUID ownerFilter = guard.visibleOwnerId().orElse(null);
		String owner = ownerFilter == null ? "" : " and q.owner_id = :owner";

		List<PricePoint> quoted = points(
				"select q.quote_no, q.revision_no, q.sent_at, q.currency, q.incoterm, l.price_per_ton from quote q "
						+ "join quote_line l on l.quote_id = q.id where " + SENT + " and l.price_per_ton is not null "
						+ "and q.customer_id = :customer and l.product_category = :category" + owner
						+ " order by q.sent_at desc, q.revision_no desc, l.line_no, q.id limit 3",
				customerId, category, ownerFilter);
		List<PricePoint> won = points(
				"select q.quote_no, q.revision_no, q.won_at, q.currency, q.incoterm, l.won_price_per_ton from quote q "
						+ "join quote_line l on l.quote_id = q.id where q.status = 'WON' and l.won_price_per_ton is not null "
						+ "and q.customer_id = :customer and l.product_category = :category" + owner
						+ " order by q.won_at desc, q.revision_no desc, l.line_no, q.id limit 3",
				customerId, category, ownerFilter);
		String targetPerTon = "(case l.unit when 'TON' then p.target_price when 'KG' then p.target_price * 1000 "
				+ "else case when l.unit_weight_kg > 0 then p.target_price * 1000 / l.unit_weight_kg end end)";
		List<PricePoint> target = points(
				"select q.quote_no, q.revision_no, cast(a.created_at at time zone 'Europe/Istanbul' as date), q.currency, "
						+ "q.incoterm, round(" + targetPerTon + ", 2) from quote_activity_line_price p "
						+ "join quote_activity a on a.id = p.activity_id join quote_line l on l.id = p.quote_line_id "
						+ "join quote q on q.id = l.quote_id where " + targetPerTon + " is not null "
						+ "and q.customer_id = :customer and l.product_category = :category" + owner
						+ " order by a.seq desc, a.id limit 3",
				customerId, category, ownerFilter);

		Query median = em.createNativeQuery("select q.currency, q.freight_included, "
				+ "percentile_cont(0.5) within group (order by l.price_per_ton), count(*) from quote q "
				+ "join quote_line l on l.quote_id = q.id join customer c on c.id = q.customer_id where " + SENT
				+ " and l.price_per_ton is not null and l.product_category = :category and c.country_code = :country "
				+ "and q.sent_at >= :since group by 1, 2 order by 1, 2");
		median.setParameter("category", category.name());
		median.setParameter("country", customer.getCountryCode());
		median.setParameter("since", clock.today().minusDays(MEDIAN_DAYS));
		@SuppressWarnings("unchecked")
		List<Object[]> medianRows = median.getResultList();
		List<CountryMedian> medians = medianRows.stream()
				.map(r -> new CountryMedian((String) r[0], Boolean.TRUE.equals(r[1]) ? "FREIGHT_INCLUDED" : "FREIGHT_EXCLUDED",
						new BigDecimal(r[2].toString()).setScale(2, RoundingMode.HALF_UP).toPlainString(),
						((Number) r[3]).intValue()))
				.toList();
		return new PriceHistory(customerId, category, quoted, won, target, MEDIAN_DAYS, medians);
	}

	private List<PricePoint> points(String sql, UUID customerId, ProductCategory category, UUID owner) {
		Query query = em.createNativeQuery(sql);
		query.setParameter("customer", customerId);
		query.setParameter("category", category.name());
		if (owner != null) {
			query.setParameter("owner", owner);
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = query.getResultList();
		return rows.stream().map(r -> new PricePoint((String) r[0], ((Number) r[1]).intValue(), toDate(r[2]), (String) r[3],
				(String) r[4], new BigDecimal(r[5].toString()).setScale(2, RoundingMode.HALF_UP).toPlainString())).toList();
	}

	private static LocalDate toDate(Object o) {
		return o instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) o;
	}
}
