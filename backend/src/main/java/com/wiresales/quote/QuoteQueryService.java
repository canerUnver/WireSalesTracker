package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerNameNormalizer;
import com.wiresales.customer.CustomerService;
import com.wiresales.quote.QuoteDtos.FollowUpCounts;
import com.wiresales.quote.QuoteDtos.FollowUpLists;
import com.wiresales.quote.QuoteDtos.PrefillResponse;
import com.wiresales.quote.QuoteDtos.QuoteDefaults;
import com.wiresales.quote.QuoteDtos.QuotePage;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Nulls;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side: My follow-ups, My open quotes, Team quotes (manager), pre-fill and form defaults. Ownership is part of
 * every query; a rep's lists never contain other reps' quotes.
 */
@Service
public class QuoteQueryService {

	private static final List<QuoteStatus> OPEN = List.of(QuoteStatus.DRAFT, QuoteStatus.SENT, QuoteStatus.NEGOTIATING);
	private static final List<QuoteStatus> LIVE = List.of(QuoteStatus.SENT, QuoteStatus.NEGOTIATING);
	/** Statuses a customer's "latest quote" may come from for pre-fill: everything that was actually sent. */
	private static final List<QuoteStatus> PREFILL_SOURCES = List.of(QuoteStatus.SENT, QuoteStatus.NEGOTIATING,
			QuoteStatus.WON, QuoteStatus.LOST, QuoteStatus.EXPIRED);
	/** A live quote is "expiring soon" when it is valid for 0 to this many more days (same threshold as the open-pipeline report). */
	public static final int EXPIRING_SOON_DAYS = 3;
	/** Sort keys of the quote lists (BE-03). */
	private static final Set<String> SORT_KEYS = Set.of("sentAt", "validUntil", "nextFollowUpDate", "customer", "tons",
			"status");

	/**
	 * Extra list options. {@code followUp=due}: live quotes whose next follow-up date is today or earlier (the rule of
	 * My follow-ups). {@code expiring=soon}: live quotes valid for 0 to 3 more days. {@code sort} is one of sentAt,
	 * validUntil, nextFollowUpDate, customer (Turkish collation), tons, status; {@code dir} asc or desc. Rows without a
	 * value always come last. Every sort ends with createdAt (newest first) and id, so pages never repeat or skip rows.
	 */
	public record ListOptions(String followUp, String expiring, String sort, String dir) {

		public static ListOptions none() {
			return new ListOptions(null, null, null, null);
		}
	}

	private final QuoteRepository quotes;
	private final CustomerService customers;
	private final OwnershipGuard guard;
	private final QuoteMapper mapper;
	private final QuoteSettings settings;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public QuoteQueryService(QuoteRepository quotes, CustomerService customers, OwnershipGuard guard, QuoteMapper mapper,
			QuoteSettings settings, CurrentUserProvider currentUser, BusinessClock clock) {
		this.quotes = quotes;
		this.customers = customers;
		this.guard = guard;
		this.mapper = mapper;
		this.settings = settings;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/**
	 * Due: own SENT/NEGOTIATING quotes with nextFollowUpDate on or before today, most overdue first, then biggest
	 * value. Recently expired: own EXPIRED quotes whose validity ended in the last 7 days. "Own" applies to managers too.
	 */
	@Transactional(readOnly = true)
	public FollowUpLists myFollowUps() {
		return myFollowUps(null);
	}

	/**
	 * Same lists; with {@code limit} each list holds at most that many rows (1 to 100) and {@code counts} still carries
	 * the full size of each list. Without a limit the lists are complete.
	 */
	@Transactional(readOnly = true)
	public FollowUpLists myFollowUps(Integer limit) {
		if (limit != null && (limit < 1 || limit > 100)) {
			throw ApiException.validation("limit", "1 ile 100 arasında olmalıdır.");
		}
		UUID me = currentUser.id();
		LocalDate today = clock.today();
		Specification<Quote> dueSpec = owner(me).and(statusIn(LIVE)).and(followUpDue(today));
		Sort dueSort = Sort.by(Sort.Order.asc("nextFollowUpDate"), Sort.Order.desc("quoteTotal"), Sort.Order.asc("id"));
		Specification<Quote> expiredSpec = owner(me).and(statusIn(List.of(QuoteStatus.EXPIRED)))
				.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("validUntil"), today.minusDays(7)));
		Sort expiredSort = Sort.by(Sort.Order.desc("validUntil"), Sort.Order.asc("id"));
		Specification<Quote> expiringSpec = owner(me).and(statusIn(LIVE)).and(expiringSoon(today));
		Sort expiringSort = Sort.by(Sort.Order.asc("validUntil"), Sort.Order.desc("quoteTotal"), Sort.Order.asc("id"));

		Page<Quote> due = followUpPage(dueSpec, dueSort, limit);
		Page<Quote> expired = followUpPage(expiredSpec, expiredSort, limit);
		Page<Quote> expiring = followUpPage(expiringSpec, expiringSort, limit);
		return new FollowUpLists(mapper.summaries(due.getContent()), mapper.summaries(expired.getContent()),
				mapper.summaries(expiring.getContent()), new FollowUpCounts(due.getTotalElements(),
						expiring.getTotalElements(), expired.getTotalElements()));
	}

	private Page<Quote> followUpPage(Specification<Quote> spec, Sort sort, Integer limit) {
		if (limit == null) {
			List<Quote> all = quotes.findAll(spec, sort);
			return new org.springframework.data.domain.PageImpl<>(all, Pageable.unpaged(), all.size());
		}
		return quotes.findAll(spec, PageRequest.of(0, limit, sort));
	}

	// ------------------------------------------------------------------ Bugün focus list (BE-12, BE-14)

	/** Days a follow-up may be late before it counts as "old overdue" is a setting; the focus groups are defined below. */
	static final String GROUP_OVERDUE = "overdue";
	static final String GROUP_TODAY = "today";
	static final String GROUP_WEEK = "week";
	static final String GROUP_OVERDUE_OLD = "overdueold";

	/** Sunday of the current Istanbul week (today itself on a Sunday). */
	static LocalDate weekEnd(LocalDate today) {
		return today.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.SUNDAY));
	}

	/**
	 * The Bugün lists of a rep (BE-12). Live quotes only; every quote is in at most one group, and the one reason is
	 * picked by OVERDUE > EXPIRES_TODAY > FOLLOW_UP_TODAY > EXPIRES_ON > FOLLOW_UP_ON.
	 * <ul>
	 * <li>overdue: follow-up 1 to {@code oldOverdueDays} days before today, most overdue first;</li>
	 * <li>today: follow-up today or validity ends today (and not overdue);</li>
	 * <li>thisWeek: follow-up from tomorrow to the Sunday of this week, or validity ends in 1 to 3 days;</li>
	 * <li>overdueOld: follow-up more than {@code oldOverdueDays} days late; only counted, in no list.</li>
	 * </ul>
	 * {@code ownerId} is another rep's list: manager only (403 for a rep). {@code limit} (1 to 100, default 10) caps each
	 * list; the counts hold the full sizes. recentlyExpired is the list of My follow-ups (EXPIRED in the last 7 days).
	 */
	@Transactional(readOnly = true)
	public QuoteDtos.FocusLists myFocus(Integer limit, UUID ownerId) {
		int cap = limit == null ? 10 : limit;
		if (cap < 1 || cap > 100) {
			throw ApiException.validation("limit", "1 ile 100 arasında olmalıdır.");
		}
		UUID me = currentUser.id();
		if (ownerId != null && !ownerId.equals(me) && !currentUser.isManager()) {
			throw ApiException.forbidden();
		}
		UUID owner = ownerId == null ? me : ownerId;
		LocalDate today = clock.today();
		LocalDate weekEnd = weekEnd(today);
		int old = settings.oldOverdueDays();

		Sort overdueSort = Sort.by(Sort.Order.asc("nextFollowUpDate"), Sort.Order.desc("totalTons"), Sort.Order.asc("id"));
		Sort todaySort = Sort.by(Sort.Order.asc("validUntil"), Sort.Order.desc("totalTons"), Sort.Order.asc("id"));
		Sort weekSort = Sort.by(Sort.Order.asc("nextFollowUpDate").nullsLast(), Sort.Order.asc("validUntil"),
				Sort.Order.desc("totalTons"), Sort.Order.asc("id"));
		Page<Quote> overdue = quotes.findAll(owner(owner).and(focusGroup(GROUP_OVERDUE, today, old)),
				PageRequest.of(0, cap, overdueSort));
		Page<Quote> todayPage = quotes.findAll(owner(owner).and(focusGroup(GROUP_TODAY, today, old)),
				PageRequest.of(0, cap, todaySort));
		Page<Quote> week = quotes.findAll(owner(owner).and(focusGroup(GROUP_WEEK, today, old)),
				PageRequest.of(0, cap, weekSort));
		long overdueOld = quotes.count(owner(owner).and(focusGroup(GROUP_OVERDUE_OLD, today, old)));
		Page<Quote> expired = quotes.findAll(owner(owner).and(statusIn(List.of(QuoteStatus.EXPIRED)))
				.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("validUntil"), today.minusDays(7))),
				PageRequest.of(0, cap, Sort.by(Sort.Order.desc("validUntil"), Sort.Order.asc("id"))));

		return new QuoteDtos.FocusLists(
				mapper.focusItems(overdue.getContent(), q -> reason(GROUP_OVERDUE, q, today)),
				mapper.focusItems(todayPage.getContent(), q -> reason(GROUP_TODAY, q, today)),
				mapper.focusItems(week.getContent(), q -> reason(GROUP_WEEK, q, today)),
				mapper.focusItems(expired.getContent(), q -> new QuoteDtos.FocusReason("EXPIRED",
						(int) ChronoUnit.DAYS.between(q.validUntil, today), q.validUntil)),
				new QuoteDtos.FocusCounts(overdue.getTotalElements(), todayPage.getTotalElements(), week.getTotalElements(),
						overdueOld, expired.getTotalElements()),
				old, weekEnd);
	}

	/** The single reason of a quote in a focus group (see {@link #myFocus}). */
	private static QuoteDtos.FocusReason reason(String group, Quote q, LocalDate today) {
		return switch (group) {
			case GROUP_OVERDUE -> new QuoteDtos.FocusReason("OVERDUE",
					(int) ChronoUnit.DAYS.between(q.nextFollowUpDate, today), q.nextFollowUpDate);
			case GROUP_TODAY -> today.equals(q.validUntil) ? new QuoteDtos.FocusReason("EXPIRES_TODAY", 0, q.validUntil)
					: new QuoteDtos.FocusReason("FOLLOW_UP_TODAY", 0, q.nextFollowUpDate);
			default -> q.validUntil != null && q.validUntil.isAfter(today) && !q.validUntil.isAfter(today.plusDays(EXPIRING_SOON_DAYS))
					? new QuoteDtos.FocusReason("EXPIRES_ON", (int) ChronoUnit.DAYS.between(today, q.validUntil), q.validUntil)
					: new QuoteDtos.FocusReason("FOLLOW_UP_ON", (int) ChronoUnit.DAYS.between(today, q.nextFollowUpDate),
							q.nextFollowUpDate);
		};
	}

	/**
	 * Membership of one focus group (live quotes only). The groups never overlap: overdue and overdueOld need a
	 * follow-up before today, today and week need none (or one from today on), and week leaves out what is due today.
	 */
	private static Specification<Quote> focusGroup(String group, LocalDate today, int oldOverdueDays) {
		return statusIn(LIVE).and((root, query, cb) -> {
			var follow = root.<LocalDate>get("nextFollowUpDate");
			var valid = root.<LocalDate>get("validUntil");
			LocalDate oldest = today.minusDays(oldOverdueDays);
			return switch (group) {
				case GROUP_OVERDUE -> cb.between(follow, oldest, today.minusDays(1));
				case GROUP_OVERDUE_OLD -> cb.lessThan(follow, oldest);
				case GROUP_TODAY -> cb.and(cb.or(cb.isNull(follow), cb.greaterThanOrEqualTo(follow, today)),
						cb.or(cb.equal(follow, today), cb.equal(valid, today)));
				default -> cb.and(cb.or(cb.isNull(follow), cb.greaterThan(follow, today)),
						cb.or(cb.isNull(valid), cb.notEqual(valid, today)),
						cb.or(cb.between(follow, today.plusDays(1), weekEnd(today)),
								cb.between(valid, today.plusDays(1), today.plusDays(EXPIRING_SOON_DAYS))));
			};
		});
	}

	/** Own DRAFT/SENT/NEGOTIATING quotes, optionally one status, sorted by validUntil ascending (DRAFTs last) unless asked otherwise. */
	@Transactional(readOnly = true)
	public QuotePage myOpen(QuoteStatus status, UUID customerId, String q, ListOptions options, int page, int size) {
		if (status != null && !OPEN.contains(status)) {
			throw ApiException.validation("status", "Geçersiz durum; DRAFT, SENT veya NEGOTIATING olmalıdır.");
		}
		Specification<Quote> spec = owner(currentUser.id()).and(statusIn(status == null ? OPEN : List.of(status)))
				.and(options(options, "validUntil", false));
		return page(withFilters(spec, customerId, q), page, size);
	}

	/**
	 * Own quotes in all statuses (superseded revisions only when asked for), optional status list, customer and text
	 * (quote number or customer name), newest sent first by default. "Own" applies to managers too.
	 */
	@Transactional(readOnly = true)
	public QuotePage mine(List<QuoteStatus> statuses, UUID customerId, String q, ListOptions options, int page, int size) {
		Specification<Quote> spec = owner(currentUser.id()).and(options(options, "sentAt", true));
		spec = spec.and(statuses == null || statuses.isEmpty() ? statusNot(QuoteStatus.SUPERSEDED) : statusIn(statuses));
		return page(withFilters(spec, customerId, q), page, size);
	}

	/**
	 * Manager only (403 for reps): all non-superseded quotes of all users, filter by rep, status (one or several),
	 * customer country and a sentAt range (both ends inclusive), newest sent first by default.
	 */
	@Transactional(readOnly = true)
	public QuotePage team(UUID ownerId, List<QuoteStatus> statuses, String countryCode, LocalDate sentFrom,
			LocalDate sentTo, UUID customerId, String q, ListOptions options, int page, int size) {
		currentUser.requireManager();
		if (sentFrom != null && sentTo != null && sentFrom.isAfter(sentTo)) {
			throw ApiException.validation("sentFrom", "Başlangıç tarihi bitiş tarihinden sonra olamaz.");
		}
		Specification<Quote> spec = statusNot(QuoteStatus.SUPERSEDED).and(options(options, "sentAt", true));
		if (ownerId != null) {
			spec = spec.and(owner(ownerId));
		}
		// NOT_QUOTED stays out of the default list; it is reachable with the status filter.
		spec = spec.and(statuses != null && !statuses.isEmpty() ? statusIn(statuses) : statusNot(QuoteStatus.NOT_QUOTED));
		if (countryCode != null && !countryCode.isBlank()) {
			spec = spec.and(customerCountry(countryCode.trim().toUpperCase(Locale.ROOT)));
		}
		if (sentFrom != null) {
			spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.<LocalDate>get("sentAt"), sentFrom));
		}
		if (sentTo != null) {
			spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.<LocalDate>get("sentAt"), sentTo));
		}
		return page(withFilters(spec, customerId, q), page, size);
	}

	/**
	 * Pre-fill once a customer is picked (404 if it is not visible to the caller): terms of the customer's latest sent
	 * quote among the quotes the caller can see. With no earlier quote only the Incoterm place defaults are returned.
	 */
	@Transactional(readOnly = true)
	public PrefillResponse prefill(UUID customerId) {
		customers.requireVisible(customerId);
		Specification<Quote> spec = guard.<Quote>visibleTo("ownerId")
				.and((root, query, cb) -> cb.equal(root.get("customerId"), customerId))
				.and(statusIn(PREFILL_SOURCES));
		return quotes.findAll(spec, PageRequest.of(0, 1, Sort.by(Sort.Order.desc("sentAt"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"))))
				.stream().findFirst()
				.map(q -> new PrefillResponse(customerId, q.id, q.quoteNo, q.currency, q.incoterm, q.namedPlace,
						q.advancePercent, q.balanceMethod, q.paymentNote, settings.defaultPlaces()))
				.orElseGet(() -> new PrefillResponse(customerId, null, null, null, null, null, null, null, null,
						settings.defaultPlaces()));
	}

	@Transactional(readOnly = true)
	public QuoteDefaults defaults() {
		return new QuoteDefaults(settings.defaultValidityDays(), settings.followUpBusinessDays(),
				settings.tonsPerContainer().toPlainString(), settings.defaultPlaces(), settings.maxBackdateDays());
	}

	private QuotePage page(Specification<Quote> spec, int page, int size) {
		Page<Quote> result = quotes.findAll(spec, PageRequest.of(page, size));
		return new QuotePage(mapper.summaries(result.getContent()), page, size, result.getTotalElements());
	}

	private static Specification<Quote> withFilters(Specification<Quote> spec, UUID customerId, String q) {
		if (customerId != null) {
			spec = spec.and((root, query, cb) -> cb.equal(root.get("customerId"), customerId));
		}
		return q == null || q.isBlank() ? spec : spec.and(text(q.trim()));
	}

	/**
	 * Quote number contains the text (case-insensitive) or the customer's normalized name contains the normalized text,
	 * which folds Turkish characters and case the same way as the customer search. LIKE wildcards are literal.
	 */
	private static Specification<Quote> text(String text) {
		return (root, query, cb) -> {
			var byNumber = cb.like(cb.lower(root.<String>get("quoteNo")), like(text.toLowerCase(Locale.ROOT)), '\\');
			String key = CustomerNameNormalizer.searchKey(text);
			if (key.isEmpty()) {
				return byNumber;
			}
			// Uncorrelated "customer_id IN (matching customers)": PostgreSQL evaluates the customer match once (trigram
			// index) and hashes it, instead of probing the customer table once per quote row like EXISTS did.
			Subquery<UUID> sub = query.subquery(UUID.class);
			Root<Customer> c = sub.from(Customer.class);
			sub.select(c.<UUID>get("id")).where(cb.like(c.<String>get("normalizedName"), like(key), '\\'));
			return cb.or(byNumber, root.<UUID>get("customerId").in(sub));
		};
	}

	private static String like(String s) {
		return "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}

	private static Specification<Quote> owner(UUID ownerId) {
		return (root, query, cb) -> cb.equal(root.get("ownerId"), ownerId);
	}

	private static Specification<Quote> statusIn(Collection<QuoteStatus> statuses) {
		return (root, query, cb) -> root.get("status").in(statuses);
	}

	private static Specification<Quote> statusNot(QuoteStatus status) {
		return (root, query, cb) -> cb.notEqual(root.get("status"), status);
	}

	/** The follow-up date is today or earlier (live quotes only; combine with statusIn(LIVE)). */
	private static Specification<Quote> followUpDue(LocalDate today) {
		return (root, query, cb) -> cb.lessThanOrEqualTo(root.<LocalDate>get("nextFollowUpDate"), today);
	}

	/** due, or one of the Bugün groups (BE-14: overdue, today, week, overdueOld); 400 for anything else. */
	private Specification<Quote> followUpFilter(String value, LocalDate today) {
		return switch (value) {
			case "due" -> statusIn(LIVE).and(followUpDue(today));
			case GROUP_OVERDUE, GROUP_TODAY, GROUP_WEEK, GROUP_OVERDUE_OLD -> focusGroup(value, today, settings.oldOverdueDays());
			default -> throw ApiException.validation("followUp", "Geçersiz değer; due, overdue, today, week veya overdueOld olmalıdır.");
		};
	}

	/** Valid for 0 to {@value #EXPIRING_SOON_DAYS} more days (combine with statusIn(LIVE)). */
	private static Specification<Quote> expiringSoon(LocalDate today) {
		return (root, query, cb) -> cb.between(root.<LocalDate>get("validUntil"), today, today.plusDays(EXPIRING_SOON_DAYS));
	}

	/** The quote's customer is in the given country (subquery, so the quote count and paging stay correct). */
	private static Specification<Quote> customerCountry(String countryCode) {
		return (root, query, cb) -> {
			Subquery<Integer> sub = query.subquery(Integer.class);
			Root<Customer> c = sub.from(Customer.class);
			sub.select(cb.literal(1)).where(cb.equal(c.get("id"), root.get("customerId")),
					cb.equal(c.get("countryCode"), countryCode));
			return cb.exists(sub);
		};
	}

	/**
	 * The filters {@code followUp} / {@code expiring} (400 for an unknown value) plus the ordering. The default key and
	 * direction apply when {@code sort} is missing; a given sort without dir sorts ascending.
	 */
	private Specification<Quote> options(ListOptions o, String defaultKey, boolean defaultDesc) {
		ListOptions options = o == null ? ListOptions.none() : o;
		Specification<Quote> spec = (root, query, cb) -> cb.conjunction();
		LocalDate today = clock.today();
		if (options.followUp() != null && !options.followUp().isBlank()) {
			spec = spec.and(followUpFilter(options.followUp().trim().toLowerCase(Locale.ROOT), today));
		}
		if (options.expiring() != null && !options.expiring().isBlank()) {
			if (!"soon".equalsIgnoreCase(options.expiring().trim())) {
				throw ApiException.validation("expiring", "Geçersiz değer; soon olmalıdır.");
			}
			spec = spec.and(statusIn(LIVE)).and(expiringSoon(today));
		}
		String key = defaultKey;
		boolean desc = defaultDesc;
		if (options.sort() != null && !options.sort().isBlank()) {
			key = options.sort().trim();
			if (!SORT_KEYS.contains(key)) {
				throw ApiException.validation("sort",
						"Geçersiz sıralama alanı. İzin verilenler: " + SORT_KEYS.stream().sorted().toList());
			}
			desc = false;
		}
		if (options.dir() != null && !options.dir().isBlank()) {
			desc = switch (options.dir().trim().toLowerCase(Locale.ROOT)) {
				case "asc" -> false;
				case "desc" -> true;
				default -> throw ApiException.validation("dir", "Geçersiz sıralama yönü; asc veya desc olmalıdır.");
			};
		}
		return spec.and(ordering(key, desc));
	}

	/**
	 * ORDER BY key (rows without a value last), then newest created, then id (a unique tie-breaker, so pages never
	 * repeat or skip rows). Skipped in the count query. A plain ASC on validUntil is served by
	 * ix_quote_valid_until_created, sentAt by ix_quote_sent_at_created.
	 */
	private static Specification<Quote> ordering(String key, boolean desc) {
		return (root, query, cb) -> {
			if (query != null && query.getResultType() != Long.class) {
				Expression<?> expr = switch (key) {
					case "customer" -> {
						Subquery<String> sub = query.subquery(String.class);
						Root<Customer> c = sub.from(Customer.class);
						sub.select(c.<String>get("name")).where(cb.equal(c.get("id"), root.get("customerId")));
						yield ((HibernateCriteriaBuilder) cb).collate(sub, "tr_icu");
					}
					case "tons" -> root.get("totalTons");
					default -> root.get(key);
				};
				List<Order> orders = new ArrayList<>();
				orders.add(desc ? cb.desc(expr, Nulls.LAST) : cb.asc(expr, Nulls.LAST));
				orders.add(cb.desc(root.get("createdAt")));
				orders.add(cb.asc(root.get("id")));
				query.orderBy(orders);
			}
			return cb.conjunction();
		};
	}
}
