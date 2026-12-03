package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.CustomerService;
import com.wiresales.quote.QuoteDtos.LineRequest;
import com.wiresales.quote.QuoteDtos.QuoteDetail;
import com.wiresales.quote.QuoteDtos.QuoteRequest;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.quote.QuoteEnums.Unit;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Quote CRUD on DRAFTs, duplicate and single-quote reassign. Status workflow (send, follow-up, close as lost) is in
 * {@link QuoteWorkflowService}. All business rules live here and in the pure rule classes; the app only displays.
 */
@Service
public class QuoteService {

	static final int MAX_INQUIRY_AGE_DAYS = 14;

	private static final List<QuoteStatus> OPEN = List.of(QuoteStatus.DRAFT, QuoteStatus.SENT, QuoteStatus.NEGOTIATING);

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final CustomerService customers;
	private final UserRepository users;
	private final QuoteLoader loader;
	private final QuoteMapper mapper;
	private final QuoteNumberGenerator numbers;
	private final QuoteSettings settings;
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public QuoteService(QuoteRepository quotes, QuoteActivityRepository activities, CustomerService customers,
			UserRepository users, QuoteLoader loader, QuoteMapper mapper, QuoteNumberGenerator numbers,
			QuoteSettings settings, OwnershipGuard guard, CurrentUserProvider currentUser, BusinessClock clock) {
		this.quotes = quotes;
		this.activities = activities;
		this.customers = customers;
		this.users = users;
		this.loader = loader;
		this.mapper = mapper;
		this.numbers = numbers;
		this.settings = settings;
		this.guard = guard;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/** Creates a DRAFT owned by the caller. {@code ownerId}, totals and dates from the client are ignored. */
	@Transactional
	public QuoteDetail create(QuoteRequest request) {
		validate(request, null, null);
		Quote quote = new Quote(numbers.next(clock.today().getYear()), request.customerId(), guard.ownerForNewRecord(),
				clock.now());
		apply(quote, request);
		quotes.saveAndFlush(quote);
		return mapper.detail(quote);
	}

	/** Replaces the content of an own DRAFT (header and lines). Other statuses are read-only in v1. */
	@Transactional
	public QuoteDetail update(UUID id, QuoteRequest request) {
		Quote quote = loader.owned(id);
		if (quote.status != QuoteStatus.DRAFT) {
			throw ApiException.conflict("QUOTE_NOT_EDITABLE", "Yalnızca taslak teklifler düzenlenebilir.");
		}
		if (request.version() != null && request.version() != quote.version) {
			throw ApiException.conflict("CONFLICT", "Teklif başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
		}
		validate(request, quote.quoteNo, LocalDate.ofInstant(quote.createdAt, BusinessClock.ZONE));
		apply(quote, request);
		quote.touch(clock.now());
		quotes.saveAndFlush(quote);
		return mapper.detail(quote);
	}

	/** A rep deletes only their own DRAFT; no other status can be deleted. */
	@Transactional
	public void delete(UUID id) {
		Quote quote = loader.owned(id);
		if (quote.status != QuoteStatus.DRAFT) {
			throw QuoteTransitions.invalid(quote.status, null, "Yalnızca taslak teklifler silinebilir.");
		}
		quotes.delete(quote);
	}

	@Transactional(readOnly = true)
	public QuoteDetail get(UUID id) {
		return mapper.detail(loader.visible(id));
	}

	/**
	 * New DRAFT from any quote the user can read, in any status. Copies customer, lines, currency, Incoterm, place,
	 * payment terms and lead time; clears freight validity, dates and won/lost data. The caller is the owner.
	 * Assumption: the "Duplicated from" SYSTEM activity records the caller as actor (userId), not null.
	 */
	@Transactional
	public QuoteDetail duplicate(UUID id) {
		Quote source = loader.visible(id);
		customers.requireVisible(source.customerId);
		Instant now = clock.now();
		Quote copy = new Quote(numbers.next(clock.today().getYear()), source.customerId, guard.ownerForNewRecord(), now);
		copy.sourceQuoteId = source.id;
		copy.relatedQuoteNo = source.quoteNo;
		copy.currency = source.currency;
		copy.setIncoterm(source.incoterm);
		copy.namedPlace = source.namedPlace;
		copy.advancePercent = source.advancePercent;
		copy.balanceMethod = source.balanceMethod;
		copy.paymentNote = source.paymentNote;
		copy.leadTimeWeeksMin = source.leadTimeWeeksMin;
		copy.leadTimeWeeksMax = source.leadTimeWeeksMax;
		for (QuoteLine from : source.lines) {
			QuoteLine line = new QuoteLine(copy, from.lineNo);
			line.productCategory = from.productCategory;
			line.coating = from.coating;
			line.diameterMm = from.diameterMm;
			line.zincGsm = from.zincGsm;
			line.aperture = from.aperture;
			line.panelOrRollSize = from.panelOrRollSize;
			line.specification = from.specification;
			line.unit = from.unit;
			line.quantity = from.quantity;
			line.unitPrice = from.unitPrice;
			line.unitWeightKg = from.unitWeightKg;
			line.meltCountry = from.meltCountry;
			copy.lines.add(line);
		}
		copy.recalculate(settings.tonsPerContainer());
		quotes.saveAndFlush(copy);
		activities.save(QuoteActivity.system(copy.id, currentUser.id(), "Şu tekliften kopyalandı: " + source.quoteNo, now));
		return mapper.detail(copy);
	}

	/**
	 * Manager moves one quote to another active user and writes a REASSIGN activity. Reps get 403 before anything is
	 * looked up. Assumption: allowed in any status; the target must be active and different from the current owner
	 * (400 INVALID_REASSIGN_TARGET, same code as on deactivation).
	 */
	@Transactional
	public QuoteDetail reassign(UUID id, UUID newOwnerId) {
		guard.requireCanChangeOwner();
		Quote quote = loader.visible(id);
		AppUser target = users.findById(newOwnerId).filter(AppUser::isActive)
				.orElseThrow(() -> invalidTarget("Yeni sahip aktif bir kullanıcı olmalıdır."));
		if (target.getId().equals(quote.ownerId)) {
			throw invalidTarget("Teklif zaten bu kullanıcıya ait.");
		}
		// A quote's owner must own its customer. Only open quotes are checked: closed quotes are history and keep their
		// owner when a customer moves, so they may legitimately differ from the customer's owner.
		if (OPEN.contains(quote.status)) {
			UUID customerOwner = customers.requireVisible(quote.customerId).getOwnerId();
			if (!customerOwner.equals(target.getId())) {
				throw new ApiException(HttpStatus.CONFLICT, "QUOTE_CUSTOMER_OWNER_MISMATCH",
						"Yeni sahip bu teklifin müşterisine sahip değil. Bunun yerine müşteriyi devredin; açık teklifleri de onunla birlikte taşınır.",
						Map.of("customerId", quote.customerId.toString(), "customerOwnerId", customerOwner.toString()));
			}
		}
		String oldName = users.findById(quote.ownerId).map(AppUser::getFullName).orElse("bilinmiyor");
		Instant now = clock.now();
		quote.ownerId = target.getId();
		quote.touch(now);
		quotes.saveAndFlush(quote);
		activities.save(QuoteActivity.reassign(quote.id, currentUser.id(),
				"Devredildi: " + oldName + " -> " + target.getFullName(), now));
		return mapper.detail(quote);
	}

	private static ApiException invalidTarget(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REASSIGN_TARGET", message);
	}

	// ------------------------------------------------------------------ helpers

	/**
	 * @param ownQuoteNo the quote's own number on update/revise (it cannot relate to itself), null on create
	 * @param createdOn the day the quote was created (update), null on create (then today)
	 */
	void validate(QuoteRequest request, String ownQuoteNo, LocalDate createdOn) {
		// 404 (not a 400 field error) for a missing or not-visible customer, so a rep cannot probe other reps' customers.
		customers.requireVisible(request.customerId());
		Violations v = new Violations();
		QuoteRules.validateDraft(request, v);
		checkRelatedQuote(request.relatedQuoteNo(), request.customerId(), ownQuoteNo, v);
		checkInquiryDate(request.inquiryReceivedAt(), createdOn == null ? clock.today() : createdOn, v);
		v.throwIfAny();
	}

	/** The inquiry date is not in the future and at most 14 days before the quote was created (400 otherwise). */
	private void checkInquiryDate(LocalDate date, LocalDate createdOn, Violations v) {
		if (date == null) {
			return;
		}
		if (date.isAfter(clock.today())) {
			v.add("inquiryReceivedAt", "Gelecek bir tarih olamaz.");
		}
		else if (date.isBefore(createdOn.minusDays(MAX_INQUIRY_AGE_DAYS))) {
			v.add("inquiryReceivedAt", "Teklif oluşturulmadan en fazla " + MAX_INQUIRY_AGE_DAYS + " gün önce olabilir.");
		}
	}

	/**
	 * relatedQuoteNo must be the number of an existing quote of the same customer that the caller can see (the
	 * tracker spec adds "same customer" to the roadmap's "exists and is visible"). Anything else is a 400.
	 */
	private void checkRelatedQuote(String relatedNo, UUID customerId, String ownQuoteNo, Violations v) {
		String related = blankToNull(relatedNo);
		if (related == null) {
			return;
		}
		boolean ok = !related.equals(ownQuoteNo) && quotes.count(guard.<Quote>visibleTo("ownerId")
				.and((root, query, cb) -> cb.and(cb.equal(root.get("quoteNo"), related),
						cb.equal(root.get("customerId"), customerId)))) > 0;
		if (!ok) {
			v.add("relatedQuoteNo", "Aynı müşteriye ait, görebildiğiniz başka bir teklifin numarası olmalıdır.");
		}
	}

	/** Copies the request into the quote (header, then lines by position) and recomputes everything derived. */
	void apply(Quote q, QuoteRequest r) {
		q.customerId = r.customerId();
		q.currency = r.currency();
		q.setIncoterm(r.incoterm());
		q.namedPlace = blankToNull(r.namedPlace());
		q.freightValidUntil = r.freightValidUntil();
		q.advancePercent = r.advancePercent();
		q.balanceMethod = r.balanceMethod();
		q.paymentNote = blankToNull(r.paymentNote());
		q.leadTimeWeeksMin = r.leadTimeWeeksMin();
		q.leadTimeWeeksMax = r.leadTimeWeeksMax();
		q.note = blankToNull(r.note());
		q.relatedQuoteNo = blankToNull(r.relatedQuoteNo());
		if (r.inquiryReceivedAt() != null) {
			q.inquiryReceivedAt = r.inquiryReceivedAt();
		}
		q.source = r.source();
		q.sourceDetail = blankToNull(r.sourceDetail());

		List<LineRequest> in = r.lines() == null ? List.of() : r.lines();
		// Lines are updated in place by position, so line ids stay stable while the rep edits.
		while (q.lines.size() > in.size()) {
			q.lines.remove(q.lines.size() - 1);
		}
		for (int i = 0; i < in.size(); i++) {
			QuoteLine line;
			if (i < q.lines.size()) {
				line = q.lines.get(i);
			}
			else {
				line = new QuoteLine(q, i + 1);
				q.lines.add(line);
			}
			line.lineNo = i + 1;
			applyLine(line, in.get(i));
		}
		q.recalculate(settings.tonsPerContainer());
	}

	private static void applyLine(QuoteLine line, LineRequest in) {
		line.productCategory = in.productCategory();
		line.coating = in.coating();
		line.diameterMm = in.diameterMm() == null ? null : in.diameterMm().setScale(2);
		line.zincGsm = in.zincGsm();
		line.aperture = blankToNull(in.aperture());
		line.panelOrRollSize = blankToNull(in.panelOrRollSize());
		line.specification = blankToNull(in.specification());
		line.unit = in.unit();
		line.quantity = in.quantity().setScale(3);
		line.unitPrice = in.unitPrice().setScale(2);
		line.meltCountry = blankToNull(in.meltCountry()) == null ? null : in.meltCountry().trim().toUpperCase(java.util.Locale.ROOT);
		// Ignored (not stored) for TON and KG.
		boolean weighted = in.unit() != Unit.TON && in.unit() != Unit.KG;
		BigDecimal weight = in.unitWeightKg();
		line.unitWeightKg = weighted && weight != null ? weight.setScale(3) : null;
	}

	static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
