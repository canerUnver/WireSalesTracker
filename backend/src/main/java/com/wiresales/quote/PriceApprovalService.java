package com.wiresales.quote;

import static com.wiresales.quote.QuoteDtos.str;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerRepository;
import com.wiresales.quote.PriceApprovalDtos.ApprovalLineResponse;
import com.wiresales.quote.PriceApprovalDtos.ApprovalRequest;
import com.wiresales.quote.PriceApprovalDtos.ApprovalResponse;
import com.wiresales.quote.PriceApprovalDtos.DecisionRequest;
import com.wiresales.quote.PriceApprovalDtos.ProposedPrice;
import com.wiresales.quote.QuoteDtos.CustomerRef;
import com.wiresales.quote.QuotePriceChecker.LineCheck;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.wiresales.quote.PriceApprovalDtos.ApprovalPage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Price approvals: a rep asks for permission to quote below the floor price, the manager approves or rejects. Every
 * step writes a SYSTEM activity on the quote. Assumption: only the quote owner requests; a manager never needs one.
 */
@Service
public class PriceApprovalService {

	private static final Set<QuoteEnums.QuoteStatus> REQUESTABLE = Set.of(QuoteEnums.QuoteStatus.DRAFT,
			QuoteEnums.QuoteStatus.SENT, QuoteEnums.QuoteStatus.NEGOTIATING, QuoteEnums.QuoteStatus.EXPIRED);

	private final PriceApprovalRepository approvals;
	private final PriceApprovalLineRepository approvalLines;
	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final CustomerRepository customers;
	private final UserRepository users;
	private final QuoteLoader loader;
	private final QuotePriceChecker checker;
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;
	private final ApprovalInsights insights;

	public PriceApprovalService(PriceApprovalRepository approvals, PriceApprovalLineRepository approvalLines,
			QuoteRepository quotes,
			QuoteActivityRepository activities, CustomerRepository customers, UserRepository users, QuoteLoader loader,
			QuotePriceChecker checker, OwnershipGuard guard, CurrentUserProvider currentUser, BusinessClock clock,
			ApprovalInsights insights) {
		this.approvals = approvals;
		this.approvalLines = approvalLines;
		this.quotes = quotes;
		this.activities = activities;
		this.customers = customers;
		this.users = users;
		this.loader = loader;
		this.checker = checker;
		this.guard = guard;
		this.currentUser = currentUser;
		this.clock = clock;
		this.insights = insights;
	}

	/**
	 * Creates a PENDING request for the lines of the quote that are below the floor. {@code proposedPrices} (optional)
	 * replaces a line's current unit price in the check and the snapshot, so a rep can ask for a lower price before a
	 * revision. 400 when no line is below the floor, 409 when a request is already pending.
	 */
	@Transactional
	public ApprovalResponse request(UUID quoteId, ApprovalRequest r) {
		Quote q = loader.owned(quoteId);
		if (currentUser.isManager()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "NO_APPROVAL_NEEDED", "Yönetici için fiyat onayı gerekmez.");
		}
		if (!REQUESTABLE.contains(q.status)) {
			throw ApiException.conflict("QUOTE_NOT_OPEN", "Fiyat onayı yalnızca açık veya süresi dolmuş tekliflerde istenebilir.");
		}
		if (approvals.existsByQuoteIdAndStatus(q.id, PriceApproval.Status.PENDING)) {
			throw ApiException.conflict("APPROVAL_PENDING", "Bu teklif için bekleyen bir fiyat onayı talebi zaten var.");
		}
		Map<UUID, BigDecimal> proposed = readProposed(q, r.proposedPrices());

		List<LineCheck> below = new ArrayList<>();
		List<Integer> lineNos = new ArrayList<>();
		for (QuoteLine l : q.lines) {
			LineCheck c = checker.check(q, l, proposed.getOrDefault(l.id, l.unitPrice));
			if (c.belowFloor()) {
				below.add(c);
				lineNos.add(l.lineNo);
			}
		}
		if (below.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "NO_APPROVAL_NEEDED",
					"Taban fiyatın altında satır yok, onay gerekmiyor.");
		}
		Instant now = clock.now();
		PriceApproval a = approvals.saveAndFlush(new PriceApproval(q.id, currentUser.id(), r.reason().trim(),
				QuoteService.blankToNull(r.competitorInfo()), now));
		for (int i = 0; i < below.size(); i++) {
			LineCheck c = below.get(i);
			approvalLines.save(new PriceApprovalLine(a.id, lineNos.get(i), c.pricePerTon(), c.listPricePerTon(),
					c.floorPricePerTon(), c.discountPct()));
		}
		activities.save(QuoteActivity.system(q.id, currentUser.id(),
				"Fiyat onayı istendi (satır: " + lineNos + "): " + a.reason, now));
		return response(List.of(a)).get(0);
	}

	/** Manager only. PENDING to APPROVED or REJECTED; a rejection needs a note. */
	@Transactional
	public ApprovalResponse decide(UUID id, boolean approve, DecisionRequest r) {
		currentUser.requireManager();
		PriceApproval a = approvals.findById(id).orElseThrow(ApiException::notFound);
		String note = QuoteService.blankToNull(r == null ? null : r.note());
		if (!approve && note == null) {
			throw ApiException.validation("note", "Talep reddedilirken zorunludur.");
		}
		if (a.status != PriceApproval.Status.PENDING) {
			throw ApiException.conflict("INVALID_STATE", "Yalnızca bekleyen talepler sonuçlandırılabilir.");
		}
		Instant now = clock.now();
		a.status = approve ? PriceApproval.Status.APPROVED : PriceApproval.Status.REJECTED;
		a.decidedBy = currentUser.id();
		a.decidedAt = now;
		a.decisionNote = note;
		a.updatedAt = now;
		approvals.saveAndFlush(a);
		activities.save(QuoteActivity.system(a.quoteId, currentUser.id(),
				"Fiyat onayı: " + a.status + (note == null ? "" : " - " + note), now));
		return response(List.of(a)).get(0);
	}

	/**
	 * A rep sees own requests, a manager all; optional status and quote filters; newest first, one page at a time
	 * (the full list used to be returned at once).
	 */
	@Transactional(readOnly = true)
	public ApprovalPage list(PriceApproval.Status status, UUID quoteId, UUID repId, String country, String q, String sort,
			int page, int size) {
		// Validate first: a bad sort or country is a 400 for everyone.
		PriceApprovalQuery.ApprovalSort order = PriceApprovalQuery.parseSort(sort, status);
		String countryCode = PriceApprovalQuery.parseCountry(country);
		String text = PriceApprovalQuery.parseText(q);
		UUID onlyOwn = guard.visibleOwnerId().orElse(null);
		Specification<PriceApproval> spec = PriceApprovalQuery.of(status, quoteId, repId, onlyOwn, countryCode, text, order);
		// The order is part of the specification (sort keys that need the quote or the lines), so the page is unsorted.
		Page<PriceApproval> result = approvals.findAll(spec, PageRequest.of(page, size));
		return new ApprovalPage(response(result.getContent()), page, size, result.getTotalElements());
	}

	// ----------------------------------------------------------------- helpers

	private Map<UUID, BigDecimal> readProposed(Quote q, List<ProposedPrice> inputs) {
		Map<UUID, BigDecimal> proposed = new HashMap<>();
		if (inputs == null) {
			return proposed;
		}
		Violations v = new Violations();
		Map<UUID, QuoteLine> byId = q.lines.stream().collect(Collectors.toMap(l -> l.id, Function.identity()));
		for (int i = 0; i < inputs.size(); i++) {
			ProposedPrice in = inputs.get(i);
			QuoteLine line = byId.get(in.quoteLineId());
			String field = "proposedPrices[" + i + "]";
			if (line == null) {
				v.add(field + ".quoteLineId", "Bu teklifin bir satırı değil.");
			}
			else if (proposed.containsKey(line.id)) {
				v.add(field + ".quoteLineId", "Aynı satır birden fazla kez girilmiş.");
			}
			else {
				int before = v.count();
				QuoteMath.checkUnitPrice(v, field + ".unitPrice", line.unit, in.unitPrice(), q.currency);
				if (v.count() == before) {
					proposed.put(line.id, in.unitPrice().setScale(2));
				}
			}
		}
		v.throwIfAny();
		return proposed;
	}

	private List<ApprovalResponse> response(List<PriceApproval> list) {
		if (list.isEmpty()) {
			return List.of();
		}
		Map<UUID, Quote> quoteById = quotes.findAllById(list.stream().map(a -> a.quoteId).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(q -> q.id, Function.identity()));
		Map<UUID, Customer> customerById = customers
				.findAllById(quoteById.values().stream().map(q -> q.customerId).collect(Collectors.toSet())).stream()
				.collect(Collectors.toMap(Customer::getId, Function.identity()));
		Set<UUID> userIds = new java.util.HashSet<>();
		list.forEach(a -> {
			userIds.add(a.requestedBy);
			if (a.decidedBy != null) {
				userIds.add(a.decidedBy);
			}
		});
		Map<UUID, AppUser> userById = users.findAllById(userIds).stream()
				.collect(Collectors.toMap(AppUser::getId, Function.identity()));
		Map<UUID, List<PriceApprovalLine>> linesByApproval = approvalLines
				.findByApprovalIdIn(list.stream().map(a -> a.id).toList()).stream()
				.collect(Collectors.groupingBy(l -> l.approvalId));
		LocalDate today = clock.today();
		Set<UUID> customerIds = customerById.keySet();
		Map<UUID, ApprovalInsights.WonTons> wonTons = insights.wonTons12m(customerIds, today);
		Map<UUID, Map<Integer, QuoteEnums.ProductCategory>> categories = insights.categories(quoteById.keySet());
		Set<QuoteEnums.ProductCategory> usedCategories = categories.values().stream().flatMap(m -> m.values().stream())
				.collect(Collectors.toSet());
		List<ApprovalInsights.LastWon> wonLines = insights.wonLines(customerIds, usedCategories);
		return list.stream().map(a -> {
			Quote q = quoteById.get(a.quoteId);
			Customer c = q == null ? null : customerById.get(q.customerId);
			LocalDate requestedOn = LocalDate.ofInstant(a.createdAt, BusinessClock.ZONE);
			List<PriceApprovalLine> own = linesByApproval.getOrDefault(a.id, List.of()).stream()
					.sorted(java.util.Comparator.comparingInt(l -> l.lineNo)).toList();
			List<ApprovalLineResponse> lines = own.stream().map(l -> {
				QuoteEnums.ProductCategory cat = q == null ? null
						: categories.getOrDefault(q.id, Map.of()).get(l.lineNo);
				ApprovalInsights.LastWon last = q == null || cat == null ? null : wonLines.stream()
						.filter(w -> w.customerId().equals(q.customerId) && w.category() == cat
								&& !w.quoteNo().equals(q.quoteNo) && !w.wonAt().isAfter(requestedOn))
						.findFirst().orElse(null);
				return new ApprovalLineResponse(l.lineNo, str(l.pricePerTon), str(l.listPricePerTon),
						str(l.floorPricePerTon), str(l.discountPct), cat, belowFloor(l), last == null ? null : str(last.pricePerTon()),
						last == null ? null : last.currency(), last == null ? null : last.wonAt());
			}).toList();
			// The line with the largest discount against the list price on the request (the lowest line number on a tie).
			PriceApprovalLine max = own.stream().max(java.util.Comparator.comparing((PriceApprovalLine l) -> l.discountPct)
					.thenComparing(l -> -l.lineNo)).orElse(null);
			ApprovalInsights.WonTons won = c == null ? null : wonTons.get(c.getId());
			return new ApprovalResponse(a.id, a.quoteId, q == null ? null : q.quoteNo, q == null ? 0 : q.revisionNo,
					c == null ? null : new CustomerRef(c.getId(), c.getName(), c.getCountryCode()), a.requestedBy,
					name(userById.get(a.requestedBy)), a.status, a.reason, a.competitorInfo, a.decidedBy,
					name(userById.get(a.decidedBy)), a.decidedAt, a.decisionNote, a.createdAt, lines, q == null ? null : q.currency,
					q == null ? null : str(q.quoteTotal), q == null ? null : str(q.totalTons), q != null && q.tonsIncomplete,
					max == null ? "0.00" : str(max.discountPct),
					max == null ? "0.00" : str(max.listPricePerTon.subtract(max.pricePerTon).setScale(2, RoundingMode.HALF_UP)),
					max != null && belowFloor(max), q == null ? null : paymentTerms(q.advancePercent, q.balanceMethod),
					q == null ? null : q.advancePercent, q == null ? null : q.balanceMethod, q == null ? null : q.incoterm,
					won == null ? "0" : str(won.tons().setScale(3, RoundingMode.HALF_UP)), won != null && won.incomplete());
		}).toList();
	}

	private static boolean belowFloor(PriceApprovalLine l) {
		return l.pricePerTon.compareTo(l.floorPricePerTon) < 0;
	}

	/** Short payment text for the list: advance share and balance method, e.g. "%30 peşin + CAD"; null when neither is set. */
	static String paymentTerms(Integer advancePercent, QuoteEnums.BalanceMethod balance) {
		List<String> parts = new ArrayList<>();
		if (advancePercent != null && advancePercent > 0) {
			parts.add("%" + advancePercent + " peşin");
		}
		if (balance != null) {
			parts.add(switch (balance) {
				case CAD_DP -> "CAD";
				case DA -> "DA";
				case LC_AT_SIGHT -> "L/C";
				case LC_DEFERRED -> "Vadeli L/C";
				case OPEN_ACCOUNT_INSURED -> "Açık hesap";
			});
		}
		return parts.isEmpty() ? null : String.join(" + ", parts);
	}

	private static String name(AppUser u) {
		return u == null ? null : u.getFullName();
	}
}
