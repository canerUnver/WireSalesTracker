package com.wiresales.quote;

import static com.wiresales.quote.QuoteDtos.str;

import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerRepository;
import com.wiresales.quote.QuoteDtos.ActivityResponse;
import com.wiresales.quote.QuoteDtos.CustomerRef;
import com.wiresales.quote.QuoteDtos.LineResponse;
import com.wiresales.quote.QuoteDtos.OwnerRef;
import com.wiresales.quote.QuoteDtos.QuoteLink;
import com.wiresales.quote.QuoteDtos.QuoteDetail;
import com.wiresales.quote.QuoteDtos.QuoteSummary;
import com.wiresales.quote.QuoteDtos.TargetPriceResponse;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Entity to response mapping. Looks up customers and owners in one batch per list. Call inside a transaction. */
@Component
class QuoteMapper {

	private final CustomerRepository customers;
	private final UserRepository users;
	private final QuoteActivityRepository activities;
	private final QuoteActivityLinePriceRepository linePrices;
	private final BusinessClock clock;
	private final QuoteSettings settings;
	private final QuoteRepository quotes;
	private final OwnershipGuard guard;
	private final QuotePriceChecker priceChecker;
	private final com.wiresales.trade.TradeService trade;

	QuoteMapper(CustomerRepository customers, UserRepository users, QuoteActivityRepository activities,
			QuoteActivityLinePriceRepository linePrices, BusinessClock clock, QuoteRepository quotes,
			OwnershipGuard guard, QuotePriceChecker priceChecker,
			com.wiresales.trade.TradeService trade, QuoteSettings settings) {
		this.trade = trade;
		this.settings = settings;
		this.priceChecker = priceChecker;
		this.quotes = quotes;
		this.guard = guard;
		this.customers = customers;
		this.users = users;
		this.activities = activities;
		this.linePrices = linePrices;
		this.clock = clock;
	}

	List<QuoteSummary> summaries(List<Quote> quotes) {
		Map<UUID, Customer> customerById = byId(customers.findAllById(
				quotes.stream().map(q -> q.customerId).collect(Collectors.toSet())), Customer::getId);
		Map<UUID, AppUser> userById = byId(users.findAllById(
				quotes.stream().map(q -> q.ownerId).collect(Collectors.toSet())), AppUser::getId);
		LocalDate today = clock.today();
		return quotes.stream().map(q -> summary(q, customerById.get(q.customerId), userById.get(q.ownerId), today)).toList();
	}

	private QuoteSummary summary(Quote q, Customer customer, AppUser owner, LocalDate today) {
		Integer daysOverdue = null;
		Integer daysLeft = null;
		if (q.status.isLive()) {
			if (q.nextFollowUpDate != null) {
				daysOverdue = (int) Math.max(0, ChronoUnit.DAYS.between(q.nextFollowUpDate, today));
			}
			if (q.validUntil != null) {
				daysLeft = (int) ChronoUnit.DAYS.between(today, q.validUntil);
			}
		}
		return new QuoteSummary(q.id, q.quoteNo, q.revisionNo, q.status, customerRef(customer), ownerRef(q.ownerId, owner),
				q.currency, q.incoterm, q.namedPlace, q.freightIncluded, freightExpired(q, today), str(q.quoteTotal),
				str(q.totalTons), q.tonsIncomplete, str(q.containerEstimate), q.sentAt, q.validUntil,
				q.nextFollowUpDate, daysOverdue, daysLeft, productSummary(q));
	}

	private static QuoteDtos.ProductSummary productSummary(Quote q) {
		if (q.lines.isEmpty()) {
			return null;
		}
		QuoteLine first = q.lines.get(0);
		return new QuoteDtos.ProductSummary(first.productCategory, first.specification, q.lines.size() - 1);
	}

	/** Focus-list items (BE-12): the summaries of {@code quotes} in the same order, with version, reason and postpone streak. */
	List<QuoteDtos.FocusItem> focusItems(List<Quote> list, java.util.function.Function<Quote, QuoteDtos.FocusReason> reasonOf) {
		List<QuoteSummary> summaries = summaries(list);
		Map<UUID, Integer> streaks = new HashMap<>();
		if (!list.isEmpty()) {
			activities.postponesSinceLastFollowUp(list.stream().map(q -> q.id).toList())
					.forEach(r -> streaks.put((UUID) r[0], ((Number) r[1]).intValue()));
		}
		List<QuoteDtos.FocusItem> items = new java.util.ArrayList<>();
		for (int i = 0; i < list.size(); i++) {
			Quote q = list.get(i);
			items.add(QuoteDtos.FocusItem.of(summaries.get(i), q.version, reasonOf.apply(q), streaks.getOrDefault(q.id, 0)));
		}
		return items;
	}

	QuoteDetail detail(Quote q) {
		Customer customer = customers.findById(q.customerId).orElse(null);
		Map<UUID, AppUser> userById = new HashMap<>();
		List<QuoteActivity> history = activities.findByQuoteIdOrderBySeqAsc(q.id);
		Set<UUID> userIds = history.stream().map(a -> a.userId).filter(java.util.Objects::nonNull)
				.collect(Collectors.toCollection(java.util.HashSet::new));
		userIds.add(q.ownerId);
		users.findAllById(userIds).forEach(u -> userById.put(u.getId(), u));

		Map<UUID, List<TargetPriceResponse>> pricesByActivity = new HashMap<>();
		if (!history.isEmpty()) {
			linePrices.findByActivityIdIn(history.stream().map(a -> a.id).toList()).forEach(p -> pricesByActivity
					.computeIfAbsent(p.activityId, k -> new java.util.ArrayList<>())
					.add(new TargetPriceResponse(p.quoteLineId, str(p.targetPrice))));
		}
		List<ActivityResponse> activityResponses = history.stream().map(a -> new ActivityResponse(a.id, a.type, a.userId,
				a.userId == null ? null : name(userById.get(a.userId)), a.channel, a.outcome, a.fromStatus, a.toStatus,
				a.note, a.createdAt, pricesByActivity.getOrDefault(a.id, List.of()), a.contactedOn, a.fromDate, a.toDate)).toList();
		int postpones = 0;
		for (QuoteActivity a : history) {
			if (a.type == QuoteEnums.ActivityType.FOLLOW_UP) {
				postpones = 0;
			}
			else if (a.type == QuoteEnums.ActivityType.RESCHEDULE) {
				postpones++;
			}
		}

		List<com.wiresales.trade.TradeDtos.TradeMeasureResponse> matching = customer == null ? List.of()
				: trade.matching(customer.getCountryCode(), q.lines.stream().map(l -> l.productCategory).distinct().toList());
		List<com.wiresales.trade.TradeDtos.TradeMeasureResponse> measures = matching;
		List<com.wiresales.trade.TradeDtos.Warning> warnings = warnings(q, customer, matching);
		warnings.addAll(QuoteWarnings.forQuote(q, clock.today()));

		return new QuoteDetail(q.id, q.quoteNo, q.revisionNo, q.status, customerRef(customer),
				ownerRef(q.ownerId, userById.get(q.ownerId)), q.currency, q.incoterm, q.namedPlace, q.freightIncluded,
				q.freightValidUntil, freightExpired(q, clock.today()), q.advancePercent, q.balanceMethod, q.paymentNote,
				q.leadTimeWeeksMin, q.leadTimeWeeksMax, q.sentAt, q.validityDays, q.validUntil, q.nextFollowUpDate,
				str(q.totalTons), q.tonsIncomplete, str(q.containerEstimate), str(q.quoteTotal), str(q.wonTotalTons),
				q.wonTonsIncomplete, str(q.wonTotal), q.lostReason, q.lostNote, q.competitorOrigin,
				str(q.competitorPrice), q.orderReference, q.note, q.wonAt, q.missedAt, q.sourceQuoteId, q.createdAt, q.updatedAt, q.version,
				lines(q), activityResponses, q.relatedQuoteNo, relatedTo(q),
				relatedBy(q), revisions(q), q.inquiryReceivedAt, q.source, q.sourceDetail, q.notQuotedReason,
				q.notQuotedNote, order(q), priceListChanged(q), q.tradeMeasureId,
				customer == null ? null : trade.ruleFor(customer.getCountryCode()).orElse(null), measures, warnings, postpones);
	}

	/**
	 * Warnings on an open quote; they never block. TRADE_MEASURE: one per active measure covering the customer's country
	 * and a line category. MELT_COUNTRY_MISSING: an EU customer and a line without meltCountry (the EU rule is
	 * unconfirmed, so this is advice only).
	 */
	private static List<com.wiresales.trade.TradeDtos.Warning> warnings(Quote q, Customer customer,
			List<com.wiresales.trade.TradeDtos.TradeMeasureResponse> matching) {
		List<com.wiresales.trade.TradeDtos.Warning> list = new java.util.ArrayList<>();
		if (customer == null || !q.status.isOpen()) {
			return list;
		}
		for (com.wiresales.trade.TradeDtos.TradeMeasureResponse m : matching) {
			list.add(new com.wiresales.trade.TradeDtos.Warning("TRADE_MEASURE",
					m.name() + " (" + m.type() + ", " + m.status() + ") applies to this destination and product.",
					m.id()));
		}
		if (com.wiresales.trade.EuMembers.isMember(customer.getCountryCode())
				&& q.lines.stream().anyMatch(l -> l.meltCountry == null)) {
			list.add(new com.wiresales.trade.TradeDtos.Warning("MELT_COUNTRY_MISSING",
					"AB'deki müşteriler için her satırın eritme (döküm) ülkesini girin.", null));
		}
		return list;
	}

	private QuoteDtos.OrderInfo order(Quote q) {
		if (q.orderStatus == null) {
			return null;
		}
		LocalDate autoCloseOn = autoCloseOn(q);
		return new QuoteDtos.OrderInfo(q.orderStatus, q.piNo, q.piDate, q.advanceReceivedAt, q.lcReceivedAt,
				q.confirmedAt, q.cancelledAt, q.cancelReason, q.cancelNote, QuoteOrderRules.advanceRequired(q.advancePercent),
				QuoteOrderRules.lcRequired(q.balanceMethod), q.lcLatestShipmentDate, q.lcExpiryDate, q.plannedLoadingDate,
				q.piValidUntil, q.orderRestoredAt, autoCloseOn, QuoteOrderRules.closingSoon(autoCloseOn, clock.today()));
	}

	/** The auto-close day of an order that awaits confirmation (null otherwise, or when money was received). */
	private LocalDate autoCloseOn(Quote q) {
		if (q.orderStatus != QuoteEnums.OrderStatus.AWAITING_CONFIRMATION) {
			return null;
		}
		return QuoteOrderRules.autoCloseOn(q.wonAt, q.piDate, q.orderRestoredAt, q.advanceReceivedAt, q.lcReceivedAt,
				settings.autoCloseDays(), settings.autoCloseStartDate());
	}

	/** What an order that awaits confirmation is still missing: PROFORMA, ADVANCE, LC (in that order). */
	private static List<String> missing(Quote q) {
		return QuoteOrderRules.missing(q.piDate, q.advancePercent, q.balanceMethod, q.advanceReceivedAt, q.lcReceivedAt);
	}

	List<QuoteDtos.AwaitingOrder> awaiting(List<Quote> list, int alertDays) {
		Map<UUID, Customer> customerById = byId(customers.findAllById(
				list.stream().map(q -> q.customerId).collect(Collectors.toSet())), Customer::getId);
		Map<UUID, AppUser> userById = byId(users.findAllById(
				list.stream().map(q -> q.ownerId).collect(Collectors.toSet())), AppUser::getId);
		LocalDate today = clock.today();
		return list.stream().map(q -> {
			int days = (int) ChronoUnit.DAYS.between(q.wonAt, today);
			return new QuoteDtos.AwaitingOrder(q.id, q.quoteNo, q.revisionNo, customerRef(customerById.get(q.customerId)),
					ownerRef(q.ownerId, userById.get(q.ownerId)), q.currency, str(q.wonTotal), str(q.wonTotalTons),
					Boolean.TRUE.equals(q.wonTonsIncomplete), q.wonAt, days, days > alertDays, q.piNo, q.piDate,
					q.advanceReceivedAt, q.lcReceivedAt, q.advancePercent, q.balanceMethod,
					QuoteOrderRules.advanceRequired(q.advancePercent), QuoteOrderRules.lcRequired(q.balanceMethod), missing(q),
					autoCloseOn(q), QuoteOrderRules.closingSoon(autoCloseOn(q), today));
		}).toList();
	}

	// ------------------------------------------------------------ revision and related-quote links (visible only)

	private Specification<Quote> visibleWith(Specification<Quote> extra) {
		return guard.<Quote>visibleTo("ownerId").and(extra);
	}

	private List<QuoteLink> revisions(Quote q) {
		return quotes.findAll(visibleWith((root, query, cb) -> cb.equal(root.get("quoteNo"), q.quoteNo)),
				Sort.by("revisionNo")).stream().map(QuoteMapper::link).toList();
	}

	/** The latest live revision of the quote this one points to, if the caller can see it. */
	private QuoteLink relatedTo(Quote q) {
		if (q.relatedQuoteNo == null) {
			return null;
		}
		return quotes.findAll(visibleWith((root, query, cb) -> cb.and(cb.equal(root.get("quoteNo"), q.relatedQuoteNo),
				cb.notEqual(root.get("status"), QuoteStatus.SUPERSEDED))), Sort.by(Sort.Order.desc("revisionNo")))
				.stream().findFirst().map(QuoteMapper::link).orElse(null);
	}

	/** Quotes that name this quote number as their related quote (newest first, superseded revisions left out). */
	private List<QuoteLink> relatedBy(Quote q) {
		return quotes.findAll(visibleWith((root, query, cb) -> cb.and(cb.equal(root.get("relatedQuoteNo"), q.quoteNo),
				cb.notEqual(root.get("status"), QuoteStatus.SUPERSEDED))), Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))
				.stream().map(QuoteMapper::link).toList();
	}

	private static QuoteLink link(Quote q) {
		return new QuoteLink(q.id, q.quoteNo, q.revisionNo, q.status);
	}

	/** A DRAFT shows the live list check; every other status shows the snapshot taken when it was sent. */
	private List<LineResponse> lines(Quote q) {
		boolean live = q.status == QuoteStatus.DRAFT;
		return q.lines.stream().map(l -> {
			if (live) {
				QuotePriceChecker.LineCheck c = priceChecker.live(q, l);
				return line(l, c.pricePerTon(), c.listPricePerTon(), c.floorPricePerTon(), c.discountPct(), c.belowFloor(),
						c.skipped(), null);
			}
			return line(l, l.pricePerTon, l.listPricePerTon, l.floorPricePerTon, l.discountPct, l.belowFloor,
					l.listCheckSkipped, l.floorApproval);
		}).toList();
	}

	private boolean priceListChanged(Quote q) {
		if (q.status != QuoteStatus.DRAFT) {
			return q.priceListChanged;
		}
		return priceChecker.listChanged(q, q.lines.stream().map(l -> priceChecker.live(q, l)).toList());
	}

	private static LineResponse line(QuoteLine l, java.math.BigDecimal pricePerTon, java.math.BigDecimal list,
			java.math.BigDecimal floor, java.math.BigDecimal discount, boolean belowFloor, String skipped, String approval) {
		return new LineResponse(l.id, l.lineNo, l.productCategory, l.coating, str(l.diameterMm), l.zincGsm, l.aperture,
				l.panelOrRollSize, l.specification, l.unit, str(l.quantity), str(l.unitPrice), str(l.unitWeightKg),
				str(l.estimatedTons), l.tonsUnknown, str(l.lineTotal), str(l.wonQuantity), str(l.wonTons),
				str(l.wonValue), str(l.finalUnitPrice), str(pricePerTon), str(list), str(floor), str(discount), belowFloor,
				skipped, approval, str(l.wonPricePerTon), l.meltCountry);
	}

	/** "Freight expired" badge: an open quote whose freight validity has passed. The status does not change. */
	private static boolean freightExpired(Quote q, LocalDate today) {
		return q.status.isOpen() && q.freightValidUntil != null && q.freightValidUntil.isBefore(today);
	}

	private static CustomerRef customerRef(Customer c) {
		return c == null ? null : new CustomerRef(c.getId(), c.getName(), c.getCountryCode());
	}

	private static OwnerRef ownerRef(UUID ownerId, AppUser owner) {
		return owner == null ? new OwnerRef(ownerId, null, true) : new OwnerRef(owner.getId(), owner.getFullName(), owner.isActive());
	}

	private static String name(AppUser user) {
		return user == null ? null : user.getFullName();
	}

	private static <T> Map<UUID, T> byId(Collection<T> items, java.util.function.Function<T, UUID> id) {
		return items.stream().collect(Collectors.toMap(id, t -> t));
	}
}
