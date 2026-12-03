package com.wiresales.report;

import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.report.ReportDtos.MoneyAmount;
import com.wiresales.report.SalesReportDtos.Tons;
import com.wiresales.trade.TradeMeasure;
import com.wiresales.trade.TradeService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R41 Trade-measure exposure (manager only, snapshot as of today). Matching is line-level: the customer's country is
 * in the measure's scope (EU expands to the EU-27) and the line's category is in its scope. Per active measure: open
 * quotes (SENT, NEGOTIATING), WON orders awaiting confirmation and confirmed (last 12 months; cancelled orders are
 * left out), orders won in the last 90 days with lines lacking a melt country, and losses tagged to the measure per
 * month.
 */
@Service
public class TradeExposureService {

	static final int ORDER_WINDOW_DAYS = 90;
	static final int CONFIRMED_WINDOW_DAYS = 365;

	public record OpenExposure(int quotes, Tons tons, List<MoneyAmount> value) {
	}

	public record WonExposure(int awaitingOrders, Tons awaitingTons, int confirmedOrders, Tons confirmedTons) {
	}

	public record RecentOrders(int windowDays, int orders, int ordersMissingMeltCountry, int linesMissingMeltCountry) {
	}

	public record MonthlyLoss(LocalDate month, int count, Tons tons) {
	}

	public record MeasureExposure(UUID measureId, String name, TradeMeasure.Type type, TradeMeasure.Status status,
			OpenExposure open, WonExposure won, RecentOrders recentOrders, List<MonthlyLoss> lossesByMonth) {
	}

	public record TradeMeasureExposureReport(LocalDate asOf, List<MeasureExposure> measures) {
	}

	/** One quote line of an open or won quote with the facts the matching needs. */
	private record LineRow(UUID quoteId, String status, String orderStatus, String currency, LocalDate wonAt,
			String country, ProductCategory category, BigDecimal estimatedTons, boolean tonsUnknown, BigDecimal lineTotal,
			BigDecimal wonQuantity, BigDecimal wonTons, String meltCountry) {
	}

	/** Mutable per-measure totals. */
	private static final class Totals {
		final Set<UUID> openQuotes = new HashSet<>();
		BigDecimal openTons = BigDecimal.ZERO;
		long openIncomplete;
		final Map<String, BigDecimal> openValue = new TreeMap<>();
		final Set<UUID> awaiting = new HashSet<>();
		BigDecimal awaitingTons = BigDecimal.ZERO;
		long awaitingIncomplete;
		final Set<UUID> confirmed = new HashSet<>();
		BigDecimal confirmedTons = BigDecimal.ZERO;
		long confirmedIncomplete;
		final Set<UUID> recent = new HashSet<>();
		final Set<UUID> recentMissing = new HashSet<>();
		long linesMissing;
	}

	private final EntityManager em;
	private final TradeService trade;
	private final ReportSupport support;
	private final BusinessClock clock;

	public TradeExposureService(EntityManager em, TradeService trade, ReportSupport support, BusinessClock clock) {
		this.em = em;
		this.trade = trade;
		this.support = support;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public TradeMeasureExposureReport exposure() {
		support.requireManager();
		LocalDate today = clock.today();
		List<com.wiresales.trade.TradeDtos.TradeMeasureResponse> measures = trade.activeMeasures();
		if (measures.isEmpty()) {
			// Nothing to match the lines against: skip the (large) line scan.
			return new TradeMeasureExposureReport(today, List.of());
		}
		List<LineRow> lines = lines(today);

		List<MeasureExposure> result = measures.stream().map(m -> {
			Totals t = new Totals();
			java.util.Set<String> countries = m.expandedCountries();
			for (LineRow l : lines) {
				if (l.country() != null && countries.contains(l.country()) && m.coversCategory(l.category())) {
					add(t, l, today);
				}
			}
			return new MeasureExposure(m.id(), m.name(), m.type(), m.status(),
					new OpenExposure(t.openQuotes.size(), ReportSupport.tons(t.openTons, t.openIncomplete),
							ReportSupport.money(t.openValue)),
					new WonExposure(t.awaiting.size(), ReportSupport.tons(t.awaitingTons, t.awaitingIncomplete),
							t.confirmed.size(), ReportSupport.tons(t.confirmedTons, t.confirmedIncomplete)),
					new RecentOrders(ORDER_WINDOW_DAYS, t.recent.size(), t.recentMissing.size(), (int) t.linesMissing),
					losses(m.id()));
		}).toList();
		return new TradeMeasureExposureReport(today, result);
	}

	private static void add(Totals t, LineRow l, LocalDate today) {
		if ("WON".equals(l.status())) {
			if (l.wonQuantity() == null || l.wonQuantity().signum() == 0 || "CANCELLED".equals(l.orderStatus())) {
				return;
			}
			BigDecimal tons = l.wonTons() == null ? BigDecimal.ZERO : l.wonTons();
			long incomplete = l.wonTons() == null ? 1 : 0;
			if ("AWAITING_CONFIRMATION".equals(l.orderStatus())) {
				t.awaiting.add(l.quoteId());
				t.awaitingTons = t.awaitingTons.add(tons);
				t.awaitingIncomplete += incomplete;
			}
			else if ("CONFIRMED".equals(l.orderStatus())) {
				t.confirmed.add(l.quoteId());
				t.confirmedTons = t.confirmedTons.add(tons);
				t.confirmedIncomplete += incomplete;
			}
			if (l.wonAt() != null && !l.wonAt().isBefore(today.minusDays(ORDER_WINDOW_DAYS))) {
				t.recent.add(l.quoteId());
				if (l.meltCountry() == null) {
					t.recentMissing.add(l.quoteId());
					t.linesMissing++;
				}
			}
			return;
		}
		t.openQuotes.add(l.quoteId());
		if (l.tonsUnknown() || l.estimatedTons() == null) {
			t.openIncomplete++;
		}
		else {
			t.openTons = t.openTons.add(l.estimatedTons());
		}
		if (l.currency() != null) {
			t.openValue.merge(l.currency(), l.lineTotal(), BigDecimal::add);
		}
	}

	@SuppressWarnings("unchecked")
	private List<LineRow> lines(LocalDate today) {
		Query q = em.createNativeQuery("select q.id, q.status, q.order_status, q.currency, q.won_at, c.country_code, "
				+ "l.product_category, l.estimated_tons, l.tons_unknown, l.line_total, l.won_quantity, l.won_tons, "
				+ "l.melt_country from quote_line l join quote q on q.id = l.quote_id join customer c on c.id = q.customer_id "
				+ "where q.status in ('SENT', 'NEGOTIATING') or (q.status = 'WON' and (q.order_status = 'AWAITING_CONFIRMATION' "
				+ "or q.won_at >= :since))");
		q.setParameter("since", today.minusDays(CONFIRMED_WINDOW_DAYS));
		return ((List<Object[]>) q.getResultList()).stream()
				.map(r -> new LineRow((UUID) r[0], (String) r[1], (String) r[2], (String) r[3], date(r[4]), (String) r[5],
						ProductCategory.valueOf((String) r[6]), dec(r[7]), Boolean.TRUE.equals(r[8]), dec(r[9]), dec(r[10]),
						dec(r[11]), (String) r[12]))
				.toList();
	}

	@SuppressWarnings("unchecked")
	private List<MonthlyLoss> losses(UUID measureId) {
		Query q = em.createNativeQuery("select cast(date_trunc('month', cast(q.missed_at as timestamp)) as date), count(*), "
				+ "coalesce(sum(q.total_tons), 0), count(*) filter (where q.tons_incomplete) from quote q "
				+ "where q.status = 'LOST' and q.trade_measure_id = :id and q.missed_at is not null group by 1 order by 1");
		q.setParameter("id", measureId);
		return ((List<Object[]>) q.getResultList()).stream().map(r -> new MonthlyLoss(date(r[0]),
				((Number) r[1]).intValue(), ReportSupport.tons(dec(r[2]), ((Number) r[3]).longValue()))).toList();
	}

	private static BigDecimal dec(Object o) {
		return o == null ? null : o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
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
