package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerRepository;
import com.wiresales.quote.QuoteDates.SendDates;
import com.wiresales.quote.QuoteDtos.CloseLostRequest;
import com.wiresales.quote.QuoteDtos.FinalPriceInput;
import com.wiresales.quote.QuoteDtos.FollowUpRequest;
import com.wiresales.quote.QuoteDtos.NotQuotedRequest;
import com.wiresales.quote.QuoteDtos.QuoteDetail;
import com.wiresales.quote.QuoteDtos.SendRequest;
import com.wiresales.quote.QuoteDtos.TargetPriceInput;
import com.wiresales.quote.QuoteDtos.WonQuantityInput;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.FollowUpOutcome;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The status workflow: Mark as sent, Log follow-up (all outcomes) and Close as lost. Only the owner may act. Every
 * status change appends a STATUS_CHANGE activity; every follow-up appends a FOLLOW_UP activity.
 */
@Service
public class QuoteWorkflowService {

	private static final BigDecimal MAX_COMPETITOR_PRICE = new BigDecimal("9999999999.99");

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final QuoteActivityLinePriceRepository linePrices;
	private final CustomerRepository customers;
	private final QuoteLoader loader;
	private final QuoteMapper mapper;
	private final QuoteSettings settings;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;
	private final QuotePriceChecker priceChecker;
	private final com.wiresales.trade.TradeService trade;

	public QuoteWorkflowService(QuoteRepository quotes, QuoteActivityRepository activities,
			QuoteActivityLinePriceRepository linePrices, CustomerRepository customers, QuoteLoader loader,
			QuoteMapper mapper, QuoteSettings settings, CurrentUserProvider currentUser, BusinessClock clock,
			QuotePriceChecker priceChecker, com.wiresales.trade.TradeService trade) {
		this.trade = trade;
		this.priceChecker = priceChecker;
		this.quotes = quotes;
		this.activities = activities;
		this.linePrices = linePrices;
		this.customers = customers;
		this.loader = loader;
		this.mapper = mapper;
		this.settings = settings;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	// -------------------------------------------------------------- mark as sent

	/** DRAFT to SENT. Validates the whole quote (400 with every problem), then derives the dates. */
	@Transactional
	public QuoteDetail send(UUID id, SendRequest request) {
		Quote q = loader.owned(id);
		QuoteTransitions.require(q.status, QuoteStatus.SENT);
		Customer customer = customers.findById(q.customerId).orElseThrow(ApiException::notFound);

		Violations v = new Violations();
		QuoteRules.validateForSend(q, customer.getCountryCode(), v);
		SendDates dates = QuoteDates.resolve(clock.today(), request.sentAt(), request.validityDays(),
				request.validUntil(), request.nextFollowUpDate(), settings.defaultValidityDays(),
				settings.followUpBusinessDays(), q.freightValidUntil, q.inquiryReceivedAt, null, settings.maxBackdateDays(), v);
		v.throwIfAny();

		Instant now = clock.now();
		q.sentAt = dates.sentAt();
		q.validityDays = dates.validityDays();
		q.validUntil = dates.validUntil();
		q.nextFollowUpDate = dates.nextFollowUpDate();
		q.recalculate(settings.tonsPerContainer());
		priceChecker.snapshotAtSend(q, !currentUser.isManager());
		changeStatus(q, QuoteStatus.SENT, null, now);
		return save(q, now);
	}

	// ------------------------------------------------------------- log follow-up

	@Transactional
	public QuoteDetail followUp(UUID id, FollowUpRequest r) {
		Quote q = loader.owned(id);
		FollowUpOutcome outcome = r.outcome();
		QuoteStatus target = switch (outcome) {
			case NO_RESPONSE, CUSTOMER_CONSIDERING -> q.status;
			case COUNTER_OFFER, QUESTIONS -> QuoteStatus.NEGOTIATING;
			case ACCEPTED -> QuoteStatus.WON;
			case REJECTED -> QuoteStatus.LOST;
		};
		if (!q.status.isLive()) {
			throw QuoteTransitions.invalid(q.status, target, "Takip yalnızca gönderilmiş veya görüşmedeki tekliflerde kaydedilebilir.");
		}
		if (target != q.status) {
			QuoteTransitions.require(q.status, target);
		}

		Violations v = new Violations();
		boolean closing = outcome == FollowUpOutcome.ACCEPTED || outcome == FollowUpOutcome.REJECTED;
		LocalDate contactedOn = checkContactedOn(v, r.contactedOn(), q);
		checkNextFollowUp(v, r.nextFollowUpDate(), closing, q.validUntil);
		rejectStrayFields(v, r);

		Map<UUID, QuoteLine> linesById = new HashMap<>();
		q.lines.forEach(l -> linesById.put(l.id, l));
		Map<UUID, BigDecimal> targetPrices = outcome == FollowUpOutcome.COUNTER_OFFER
				? readTargetPrices(v, r.targetPrices(), linesById, q) : Map.of();
		Map<UUID, BigDecimal> wonQuantities = outcome == FollowUpOutcome.ACCEPTED
				? readWonQuantities(v, r.wonQuantities(), linesById, q) : Map.of();
		Map<UUID, BigDecimal> finalPrices = outcome == FollowUpOutcome.ACCEPTED
				? readFinalPrices(v, r.finalUnitPrices(), linesById, q) : Map.of();
		String lostNote = QuoteService.blankToNull(r.lostNote());
		if (outcome == FollowUpOutcome.REJECTED) {
			if (r.lostReason() == null) {
				v.add("lostReason", "Teklif reddedildiğinde zorunludur.");
			}
			checkLostFields(v, r.lostReason(), lostNote, r.competitorOrigin(), r.competitorPrice());
			checkTradeMeasure(v, r.lostReason(), r.tradeMeasureId());
		}
		v.throwIfAny();

		Instant now = clock.now();
		UUID actor = currentUser.id();
		QuoteActivity followUp = activities.save(
				QuoteActivity.followUp(q.id, actor, r.channel(), outcome, QuoteService.blankToNull(r.note()), contactedOn, now));
		targetPrices.forEach((lineId, price) -> linePrices.save(new QuoteActivityLinePrice(followUp.id, lineId, price)));

		switch (outcome) {
			case ACCEPTED -> {
				q.lines.forEach(l -> l.finalUnitPrice = finalPrices.get(l.id));
				recordWin(q, wonQuantities);
				q.orderReference = QuoteService.blankToNull(r.orderReference());
			}
			case REJECTED -> {
					applyLost(q, r.lostReason(), lostNote, r.competitorOrigin(), r.competitorPrice());
					q.tradeMeasureId = r.tradeMeasureId();
				}
			default -> {
			}
		}
		q.nextFollowUpDate = closing ? null : r.nextFollowUpDate();
		if (target != q.status) {
			changeStatus(q, target, null, now, contactedOn);
		}
		return save(q, now);
	}

	// ------------------------------------------------------------ postpone (BE-13)

	/**
	 * "Ertele": moves the next follow-up date of an own SENT/NEGOTIATING quote without logging a contact. The new date
	 * follows D8 (today to validUntil; the weekend warning D9 comes with the detail). Assumption: the date must differ
	 * from the current one. Q87: from the 2nd postponement in a row without a logged follow-up a short reason ({@code
	 * note}) is required. The history gets a RESCHEDULE entry, which is not a follow-up for any report.
	 */
	@Transactional
	public QuoteDetail reschedule(UUID id, QuoteDtos.RescheduleRequest r) {
		Quote q = loader.owned(id);
		if (!q.status.isLive()) {
			throw ApiException.conflict("INVALID_STATE", "Takip tarihi yalnızca gönderilmiş veya görüşmedeki tekliflerde değiştirilebilir.");
		}
		if (r.version() != null && r.version() != q.version) {
			throw ApiException.conflict("CONFLICT", "Teklif başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
		}
		LocalDate date = r.nextFollowUpDate();
		if (date.isBefore(clock.today()) || (q.validUntil != null && date.isAfter(q.validUntil))) {
			throw ApiException.validation("nextFollowUpDate", "Bugün ile geçerlilik bitiş tarihi arasında olmalıdır.");
		}
		if (date.equals(q.nextFollowUpDate)) {
			throw ApiException.validation("nextFollowUpDate", "Mevcut takip tarihiyle aynı olamaz.");
		}
		String note = QuoteService.blankToNull(r.note());
		if (note == null && activities.postponesSinceLastFollowUp(q.id) >= 1) {
			throw ApiException.validation("note", "Takip art arda ertelendi; lütfen kısa bir neden yazın.");
		}
		Instant now = clock.now();
		activities.save(QuoteActivity.reschedule(q.id, currentUser.id(), q.nextFollowUpDate, date, note, now));
		q.nextFollowUpDate = date;
		return save(q, now);
	}

	// ------------------------------------------------------------ close as lost

	/** EXPIRED to LOST. The reason defaults to NO_RESPONSE; the same competitor and note rules apply. */
	@Transactional
	public QuoteDetail closeAsLost(UUID id, CloseLostRequest r) {
		Quote q = loader.owned(id);
		if (q.status != QuoteStatus.EXPIRED) {
			throw QuoteTransitions.invalid(q.status, QuoteStatus.LOST,
					"Kayıp olarak kapatma yalnızca süresi dolmuş tekliflerde yapılır. Bunun yerine \"Reddedildi\" sonuçlu bir takip kaydedin.");
		}
		QuoteTransitions.require(q.status, QuoteStatus.LOST);
		LostReason reason = r.lostReason() == null ? LostReason.NO_RESPONSE : r.lostReason();
		String lostNote = QuoteService.blankToNull(r.lostNote());
		Violations v = new Violations();
		checkLostFields(v, reason, lostNote, r.competitorOrigin(), r.competitorPrice());
		checkTradeMeasure(v, reason, r.tradeMeasureId());
		v.throwIfAny();

		Instant now = clock.now();
		applyLost(q, reason, lostNote, r.competitorOrigin(), r.competitorPrice());
		q.tradeMeasureId = r.tradeMeasureId();
		q.nextFollowUpDate = null;
		changeStatus(q, QuoteStatus.LOST, QuoteService.blankToNull(r.note()), now);
		return save(q, now);
	}

	// ------------------------------------------------------------------ not quoted

	/** DRAFT to NOT_QUOTED by the owner or the manager (both see the quote); a terminal status. */
	@Transactional
	public QuoteDetail notQuoted(UUID id, NotQuotedRequest r) {
		Quote q = loader.visible(id);
		QuoteTransitions.require(q.status, QuoteStatus.NOT_QUOTED);
		String note = QuoteService.blankToNull(r.note());
		if (r.reason() == QuoteEnums.NotQuotedReason.OTHER && note == null) {
			throw ApiException.validation("note", "Neden \"Diğer\" seçildiğinde zorunludur.");
		}
		Instant now = clock.now();
		q.notQuotedReason = r.reason();
		q.notQuotedNote = note;
		q.nextFollowUpDate = null;
		changeStatus(q, QuoteStatus.NOT_QUOTED, r.reason() + (note == null ? "" : ": " + note), now);
		return save(q, now);
	}

	// ----------------------------------------------------------------- helpers

	/**
	 * D13: the contact date defaults to today; when given it must be between max(sentAt, previous contact date, today
	 * minus the back-dating window) and today. Returns the effective date.
	 */
	private LocalDate checkContactedOn(Violations v, LocalDate given, Quote q) {
		LocalDate today = clock.today();
		if (given == null) {
			return today;
		}
		int window = settings.maxBackdateDays();
		LocalDate previous = activities.latestContactedOn(q.id);
		if (given.isAfter(today)) {
			v.add("contactedOn", "Gelecek bir tarih olamaz.");
		}
		else if (given.isBefore(today.minusDays(window))) {
			v.add("contactedOn", "En fazla " + window + " gün öncesi olabilir.");
		}
		else if (q.sentAt != null && given.isBefore(q.sentAt)) {
			v.add("contactedOn", "Görüşme tarihi gönderim tarihinden önce olamaz.");
		}
		else if (previous != null && given.isBefore(previous)) {
			v.add("contactedOn", "Önceki takip kaydından (" + QuoteDates.fmt(previous) + ") önce olamaz.");
		}
		return given;
	}

	private void checkNextFollowUp(Violations v, LocalDate date, boolean closing, LocalDate validUntil) {
		if (closing) {
			if (date != null) {
				v.add("nextFollowUpDate", "Teklif kazanıldığında veya kaybedildiğinde boş bırakılmalıdır.");
			}
			return;
		}
		if (date == null) {
			v.add("nextFollowUpDate", "Bu sonuç için zorunludur.");
		}
		else if (date.isBefore(clock.today()) || (validUntil != null && date.isAfter(validUntil))) {
			v.add("nextFollowUpDate", "Bugün ile geçerlilik bitiş tarihi arasında olmalıdır.");
		}
	}

	/** The optional trade measure link: only with lostReason TRADE_MEASURE, and the measure must exist. */
	private void checkTradeMeasure(Violations v, LostReason reason, UUID tradeMeasureId) {
		if (tradeMeasureId == null) {
			return;
		}
		if (reason != LostReason.TRADE_MEASURE) {
			v.add("tradeMeasureId", "Yalnızca kayıp nedeni ticaret önlemi olduğunda girilebilir.");
		}
		else if (!trade.measureExists(tradeMeasureId)) {
			v.add("tradeMeasureId", "Tanınan bir ticaret önlemi değil.");
		}
	}

	/** Outcome-specific fields sent with the wrong outcome are rejected, so a typo cannot silently disappear. */
	private static void rejectStrayFields(Violations v, FollowUpRequest r) {
		FollowUpOutcome o = r.outcome();
		if (o != FollowUpOutcome.COUNTER_OFFER && r.targetPrices() != null && !r.targetPrices().isEmpty()) {
			v.add("targetPrices", "Yalnızca karşı teklif sonucunda girilebilir.");
		}
		if (o != FollowUpOutcome.ACCEPTED && ((r.wonQuantities() != null && !r.wonQuantities().isEmpty())
				|| (r.finalUnitPrices() != null && !r.finalUnitPrices().isEmpty())
				|| QuoteService.blankToNull(r.orderReference()) != null)) {
			v.add("wonQuantities",
					"Kazanılan miktarlar, nihai birim fiyatlar ve sipariş referansı yalnızca \"Kabul edildi\" sonucunda girilebilir.");
		}
		if (o != FollowUpOutcome.REJECTED && (r.lostReason() != null || QuoteService.blankToNull(r.lostNote()) != null
				|| r.competitorOrigin() != null || r.competitorPrice() != null || r.tradeMeasureId() != null)) {
			v.add("lostReason", "Kayıp nedeni, not ve rakip alanları yalnızca \"Reddedildi\" sonucunda girilebilir.");
		}
	}

	private static Map<UUID, BigDecimal> readTargetPrices(Violations v, List<TargetPriceInput> inputs,
			Map<UUID, QuoteLine> linesById, Quote q) {
		Map<UUID, BigDecimal> result = new HashMap<>();
		if (inputs == null) {
			return result;
		}
		for (int i = 0; i < inputs.size(); i++) {
			TargetPriceInput in = inputs.get(i);
			String field = "targetPrices[" + i + "]";
			QuoteLine line = linesById.get(in.quoteLineId());
			if (line == null) {
				v.add(field + ".quoteLineId", "Bu teklifin bir satırı değil.");
			}
			else if (result.containsKey(line.id)) {
				v.add(field + ".quoteLineId", "Aynı satır birden fazla kez girilmiş.");
			}
			else {
				int before = v.count();
				QuoteMath.checkUnitPrice(v, field + ".targetPrice", line.unit, in.targetPrice(), q.currency);
				if (v.count() == before) {
					result.put(line.id, in.targetPrice().setScale(2));
				}
			}
		}
		return result;
	}

	/** Optional final agreed price per line, checked like a unit price (limits table). Lines not listed keep their price. */
	private static Map<UUID, BigDecimal> readFinalPrices(Violations v, List<FinalPriceInput> inputs,
			Map<UUID, QuoteLine> linesById, Quote q) {
		Map<UUID, BigDecimal> result = new HashMap<>();
		if (inputs == null) {
			return result;
		}
		for (int i = 0; i < inputs.size(); i++) {
			FinalPriceInput in = inputs.get(i);
			String field = "finalUnitPrices[" + i + "]";
			QuoteLine line = linesById.get(in.quoteLineId());
			if (line == null) {
				v.add(field + ".quoteLineId", "Bu teklifin bir satırı değil.");
			}
			else if (result.containsKey(line.id)) {
				v.add(field + ".quoteLineId", "Aynı satır birden fazla kez girilmiş.");
			}
			else {
				int before = v.count();
				QuoteMath.checkUnitPrice(v, field + ".finalUnitPrice", line.unit, in.finalUnitPrice(), q.currency);
				if (v.count() == before) {
					result.put(line.id, in.finalUnitPrice().setScale(2));
				}
			}
		}
		return result;
	}

	/** Every line defaults to its full quantity; given values are checked against 0 <= won <= quantity. */
	private static Map<UUID, BigDecimal> readWonQuantities(Violations v, List<WonQuantityInput> inputs,
			Map<UUID, QuoteLine> linesById, Quote q) {
		Map<UUID, BigDecimal> result = new HashMap<>();
		q.lines.forEach(l -> result.put(l.id, l.quantity));
		Set<UUID> seen = new HashSet<>();
		if (inputs != null) {
			for (int i = 0; i < inputs.size(); i++) {
				WonQuantityInput in = inputs.get(i);
				String field = "wonQuantities[" + i + "]";
				QuoteLine line = linesById.get(in.quoteLineId());
				if (line == null) {
					v.add(field + ".quoteLineId", "Bu teklifin bir satırı değil.");
					continue;
				}
				if (!seen.add(line.id)) {
					v.add(field + ".quoteLineId", "Aynı satır birden fazla kez girilmiş.");
					continue;
				}
				int before = v.count();
				QuoteMath.checkQuantity(v, field + ".wonQuantity", line.unit, in.wonQuantity(), true);
				if (v.count() == before && in.wonQuantity().compareTo(line.quantity) > 0) {
					v.add(field + ".wonQuantity", "Teklif edilen miktardan büyük olamaz. Önce teklifi revize edin.");
				}
				if (v.count() == before) {
					result.put(line.id, in.wonQuantity().setScale(3));
				}
			}
		}
		if (v.isEmpty() && result.values().stream().allMatch(w -> w.signum() == 0)) {
			v.add("wonQuantities", "En az bir satırın kazanılan miktarı 0'dan büyük olmalıdır. Hiçbir şey kazanılmadıysa \"Reddedildi\" seçin.");
		}
		return result;
	}

	/** Stores wonQuantity, wonTons and wonValue per line, and wonTotal, wonTotalTons, wonTonsIncomplete on the quote. */
	private static void recordWin(Quote q, Map<UUID, BigDecimal> wonQuantities) {
		BigDecimal total = BigDecimal.ZERO.setScale(2);
		BigDecimal tons = BigDecimal.ZERO.setScale(3);
		boolean incomplete = false;
		for (QuoteLine line : q.lines) {
			line.recordWin(wonQuantities.get(line.id));
			total = total.add(line.wonValue);
			if (line.wonTons == null) {
				incomplete = true;
			}
			else {
				tons = tons.add(line.wonTons);
			}
		}
		q.wonTotal = total;
		q.wonTotalTons = tons;
		q.wonTonsIncomplete = incomplete;
	}

	/** Lost reason rules shared by REJECTED and "Close as lost". */
	static void checkLostFields(Violations v, LostReason reason, String lostNote, CompetitorOrigin origin,
			BigDecimal competitorPrice) {
		if (reason == LostReason.OTHER && lostNote == null) {
			v.add("lostNote", "Kayıp nedeni \"Diğer\" olduğunda zorunludur.");
		}
		boolean competitorAllowed = reason == LostReason.PRICE || reason == LostReason.COMPETITOR;
		if (!competitorAllowed && (origin != null || competitorPrice != null)) {
			v.add(origin != null ? "competitorOrigin" : "competitorPrice",
					"Yalnızca kayıp nedeni fiyat veya rakip olduğunda girilebilir.");
		}
		if (competitorPrice != null && (competitorPrice.signum() <= 0 || QuoteMath.decimals(competitorPrice) > 2
				|| competitorPrice.compareTo(MAX_COMPETITOR_PRICE) > 0)) {
			v.add("competitorPrice", "Ton başına 0'dan büyük olmalıdır; en fazla 2 ondalık basamak girilebilir.");
		}
	}

	private static void applyLost(Quote q, LostReason reason, String lostNote, CompetitorOrigin origin,
			BigDecimal competitorPrice) {
		boolean competitorAllowed = reason == LostReason.PRICE || reason == LostReason.COMPETITOR;
		q.lostReason = reason;
		q.lostNote = lostNote;
		q.competitorOrigin = competitorAllowed ? origin : null;
		q.competitorPrice = competitorAllowed && competitorPrice != null ? competitorPrice.setScale(2) : null;
	}

	private void changeStatus(Quote q, QuoteStatus to, String note, Instant now) {
		changeStatus(q, to, note, now, LocalDate.ofInstant(now, BusinessClock.ZONE));
	}

	/** {@code decisionDate} becomes wonAt / missedAt (D14): the day the customer decided, not the day it was logged. */
	private void changeStatus(Quote q, QuoteStatus to, String note, Instant now, LocalDate decisionDate) {
		QuoteStatus from = q.status;
		q.status = to;
		LocalDate today = decisionDate;
		if (to == QuoteStatus.WON) {
			q.wonAt = today;
			q.clearOrder();
			q.orderStatus = QuoteEnums.OrderStatus.AWAITING_CONFIRMATION;
		}
		else if ((to == QuoteStatus.LOST || to == QuoteStatus.EXPIRED) && q.missedAt == null) {
			q.missedAt = today;
		}
		activities.save(QuoteActivity.statusChange(q.id, currentUser.id(), from, to, note, now));
	}

	private QuoteDetail save(Quote q, Instant now) {
		q.touch(now);
		quotes.saveAndFlush(q);
		return mapper.detail(q);
	}
}
