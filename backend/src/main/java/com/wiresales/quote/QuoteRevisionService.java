package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerRepository;
import com.wiresales.quote.QuoteDates.SendDates;
import com.wiresales.quote.QuoteDtos.QuoteDetail;
import com.wiresales.quote.QuoteDtos.QuoteRequest;
import com.wiresales.quote.QuoteDtos.ReopenRequest;
import com.wiresales.quote.QuoteDtos.ReviseRequest;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Quote tracker v1.1 workflow: revise (new revision, previous one SUPERSEDED) and manager reopen of WON/LOST quotes. */
@Service
public class QuoteRevisionService {

	/** A revision of an EXPIRED quote is allowed up to this many days after validUntil (tracker spec). */
	static final int REVISE_EXPIRED_WINDOW_DAYS = 30;

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final CustomerRepository customers;
	private final QuoteLoader loader;
	private final QuoteService quoteService;
	private final QuoteMapper mapper;
	private final QuoteSettings settings;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;
	private final QuotePriceChecker priceChecker;

	public QuoteRevisionService(QuoteRepository quotes, QuoteActivityRepository activities,
			CustomerRepository customers, QuoteLoader loader, QuoteService quoteService, QuoteMapper mapper,
			QuoteSettings settings, CurrentUserProvider currentUser, BusinessClock clock,
			QuotePriceChecker priceChecker) {
		this.priceChecker = priceChecker;
		this.quotes = quotes;
		this.activities = activities;
		this.customers = customers;
		this.loader = loader;
		this.quoteService = quoteService;
		this.mapper = mapper;
		this.settings = settings;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/**
	 * The owner or the manager (a rep sees only own quotes, so another rep's quote is already a 404) revises a SENT,
	 * NEGOTIATING or EXPIRED (up to 30 days after validUntil) quote. The new row has the same quoteNo, revisionNo + 1,
	 * status SENT and keeps the owner of the revised quote; the previous row becomes SUPERSEDED. Assumption: the body
	 * is a complete quote (nothing is defaulted from the previous revision except relatedQuoteNo), because it must
	 * pass the same checks as "Mark as sent".
	 */
	@Transactional
	public QuoteDetail revise(UUID id, ReviseRequest r) {
		Quote prev = loader.visible(id);
		LocalDate today = clock.today();
		boolean revisable = prev.status.isLive() || (prev.status == QuoteStatus.EXPIRED && prev.validUntil != null
				&& !prev.validUntil.plusDays(REVISE_EXPIRED_WINDOW_DAYS).isBefore(today));
		if (!revisable) {
			throw QuoteTransitions.invalid(prev.status, QuoteStatus.SUPERSEDED,
					prev.status == QuoteStatus.EXPIRED
							? "Süresi dolmuş bir teklif, geçerlilik bitişinden en fazla " + REVISE_EXPIRED_WINDOW_DAYS
									+ " gün sonrasına kadar revize edilebilir. Bunun yerine ilgili teklif numarasıyla yeni bir teklif oluşturun."
							: "Yalnızca gönderilmiş, görüşmedeki veya yakın zamanda süresi dolmuş teklifler revize edilebilir.");
		}
		String related = QuoteService.blankToNull(r.relatedQuoteNo()) != null ? r.relatedQuoteNo() : prev.relatedQuoteNo;
		QuoteRequest request = r.toQuoteRequest(prev.customerId, related);
		quoteService.validate(request, prev.quoteNo, null);
		Customer customer = customers.findById(prev.customerId).orElseThrow(ApiException::notFound);

		Instant now = clock.now();
		Quote next = new Quote(prev.quoteNo, prev.customerId, prev.ownerId, now);
		next.revisionNo = prev.revisionNo + 1;
		quoteService.apply(next, request);
		// The inquiry and its source belong to the deal, not to the revision.
		next.inquiryReceivedAt = prev.inquiryReceivedAt;
		next.source = prev.source;
		next.sourceDetail = prev.sourceDetail;

		Violations v = new Violations();
		QuoteRules.validateForSend(next, customer.getCountryCode(), v);
		SendDates dates = QuoteDates.resolve(today, r.sentAt(), r.validityDays(), r.validUntil(), r.nextFollowUpDate(),
				settings.defaultValidityDays(), settings.followUpBusinessDays(), next.freightValidUntil, next.inquiryReceivedAt,
				prev.sentAt, settings.maxBackdateDays(), v);
		v.throwIfAny();
		next.sentAt = dates.sentAt();
		next.validityDays = dates.validityDays();
		next.validUntil = dates.validUntil();
		next.nextFollowUpDate = dates.nextFollowUpDate();
		next.status = QuoteStatus.SENT;
		priceChecker.snapshotAtSend(next, !currentUser.isManager());

		QuoteStatus from = prev.status;
		prev.status = QuoteStatus.SUPERSEDED;
		prev.nextFollowUpDate = null;
		prev.touch(now);
		quotes.saveAndFlush(prev);
		quotes.saveAndFlush(next);

		UUID actor = currentUser.id();
		activities.save(QuoteActivity.statusChange(prev.id, actor, from, QuoteStatus.SUPERSEDED,
				"Revize edildi: R" + prev.revisionNo + " yerine R" + next.revisionNo + " geçti", now));
		activities.save(QuoteActivity.revision(prev.id, actor, "Yerine R" + next.revisionNo + " geçti", now));
		activities.save(QuoteActivity.revision(next.id, actor, "R" + prev.revisionNo + " teklifinin revizyonu: R" + next.revisionNo, now));
		return mapper.detail(next);
	}

	/**
	 * Manager only (403 for a rep, before anything is looked up). WON or LOST to NEGOTIATING; the note is required.
	 * Clears the won/lost data, wonAt/missedAt and the order fields. The follow-up date is today plus the business-day
	 * setting. If validUntil is past, or the body gives one, validUntil is set (default today + defaultValidityDays);
	 * validityDays is left as it was (it is the original sentAt-to-validUntil span and stays within 1 to 30).
	 */
	@Transactional
	public QuoteDetail reopen(UUID id, ReopenRequest r) {
		currentUser.requireManager();
		String note = QuoteService.blankToNull(r.note());
		LocalDate today = clock.today();
		Violations v = new Violations();
		if (note == null) {
			v.add("note", "Teklifi yeniden açmak için bir açıklama notu zorunludur.");
		}
		if (r.validUntil() != null && (!r.validUntil().isAfter(today)
				|| r.validUntil().isAfter(today.plusDays(QuoteDates.MAX_VALIDITY_DAYS)))) {
			v.add("validUntil", "Yarın ile bugünden itibaren " + QuoteDates.MAX_VALIDITY_DAYS + " gün sonrası arasında olmalıdır.");
		}
		v.throwIfAny();

		Quote q = loader.visible(id);
		if (q.status != QuoteStatus.WON && q.status != QuoteStatus.LOST) {
			throw QuoteTransitions.invalid(q.status, QuoteStatus.NEGOTIATING, "Yalnızca kazanılan veya kaybedilen teklifler yeniden açılabilir.");
		}
		QuoteStatus from = q.status;
		q.status = QuoteStatus.NEGOTIATING;
		q.clearOutcome();
		if (r.validUntil() != null) {
			q.validUntil = r.validUntil();
		}
		else if (q.validUntil == null || q.validUntil.isBefore(today)) {
			q.validUntil = today.plusDays(settings.defaultValidityDays());
		}
		LocalDate followUp = QuoteDates.addBusinessDays(today, settings.followUpBusinessDays());
		q.nextFollowUpDate = followUp.isAfter(q.validUntil) ? q.validUntil : followUp;

		Instant now = clock.now();
		q.touch(now);
		quotes.saveAndFlush(q);
		activities.save(QuoteActivity.statusChange(q.id, currentUser.id(), from, QuoteStatus.NEGOTIATING, note, now));
		return mapper.detail(q);
	}
}
