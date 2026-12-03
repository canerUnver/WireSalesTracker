package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteDtos.AwaitingConfirmation;
import com.wiresales.quote.QuoteDtos.CancelOrderRequest;
import com.wiresales.quote.QuoteDtos.OrderUpdateRequest;
import com.wiresales.quote.QuoteDtos.QuoteDetail;
import com.wiresales.quote.QuoteDtos.RestoreOrderRequest;
import com.wiresales.quote.QuoteEnums.CancelReason;
import com.wiresales.quote.QuoteEnums.OrderStatus;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Order confirmation of WON quotes: PI and received dates (the confirmation rule is in {@link QuoteOrderRules}),
 * cancellation and the "awaiting confirmation" list. The owner or a manager may act; another rep's quote is a 404.
 */
@Service
public class QuoteOrderService {

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final QuoteLoader loader;
	private final QuoteMapper mapper;
	private final QuoteSettings settings;
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public QuoteOrderService(QuoteRepository quotes, QuoteActivityRepository activities, QuoteLoader loader,
			QuoteMapper mapper, QuoteSettings settings, OwnershipGuard guard, CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.quotes = quotes;
		this.activities = activities;
		this.loader = loader;
		this.mapper = mapper;
		this.settings = settings;
		this.guard = guard;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/**
	 * Sets the given PI / received fields (null = unchanged, blank piNo clears) and re-evaluates the confirmation.
	 * Assumption: the dates cannot be cleared again; a date in the future is a 400. A cancelled order is final (409).
	 */
	@Transactional
	public QuoteDetail update(UUID id, OrderUpdateRequest r) {
		Quote q = openOrder(id);
		LocalDate today = clock.today();
		Violations v = new Violations();
		notFuture(v, "piDate", r.piDate(), today);
		notFuture(v, "advanceReceivedAt", r.advanceReceivedAt(), today);
		notFuture(v, "lcReceivedAt", r.lcReceivedAt(), today);
		// D17: a PI cannot predate the inquiry; money on account and revolving L/Cs can, within a year.
		if (r.piDate() != null && r.piDate().isBefore(q.inquiryReceivedAt)) {
			v.add("piDate", "Talep tarihinden (" + QuoteDates.fmt(q.inquiryReceivedAt) + ") önce olamaz.");
		}
		notOlderThanAYear(v, "advanceReceivedAt", r.advanceReceivedAt(), today);
		notOlderThanAYear(v, "lcReceivedAt", r.lcReceivedAt(), today);

		// Effective values after this PATCH (null in the request = unchanged).
		LocalDate piDate = r.piDate() != null ? r.piDate() : q.piDate;
		LocalDate advance = r.advanceReceivedAt() != null ? r.advanceReceivedAt() : q.advanceReceivedAt;
		LocalDate lc = r.lcReceivedAt() != null ? r.lcReceivedAt() : q.lcReceivedAt;
		LocalDate latestShipment = r.lcLatestShipmentDate() != null ? r.lcLatestShipmentDate() : q.lcLatestShipmentDate;
		LocalDate lcExpiry = r.lcExpiryDate() != null ? r.lcExpiryDate() : q.lcExpiryDate;
		LocalDate loading = r.plannedLoadingDate() != null ? r.plannedLoadingDate() : q.plannedLoadingDate;
		LocalDate piValidUntil = r.piValidUntil() != null ? r.piValidUntil() : q.piValidUntil;
		// D32: lcReceivedAt <= lcLatestShipmentDate <= lcExpiryDate
		if (latestShipment != null && lc != null && latestShipment.isBefore(lc)) {
			v.add("lcLatestShipmentDate", "Son yükleme tarihi akreditif tarihinden önce olamaz.");
		}
		if (lcExpiry != null && latestShipment != null && lcExpiry.isBefore(latestShipment)) {
			v.add("lcExpiryDate", "Akreditif geçerlilik tarihi son yükleme tarihinden önce olamaz.");
		}
		if (piValidUntil != null && piDate != null && piValidUntil.isBefore(piDate)) {
			v.add("piValidUntil", "Proforma tarihinden önce olamaz.");
		}
		LocalDate confirmedAt = QuoteOrderRules.confirmedAt(q.advancePercent, q.balanceMethod, piDate, advance, lc);
		// D33: loading cannot be planned before the order is confirmed.
		if (loading != null && confirmedAt != null && loading.isBefore(confirmedAt)) {
			v.add("plannedLoadingDate", "Planlanan yükleme tarihi sipariş onay tarihinden önce olamaz.");
		}
		v.throwIfAny();

		if (r.piNo() != null) {
			q.piNo = QuoteService.blankToNull(r.piNo());
		}
		q.piDate = piDate;
		q.advanceReceivedAt = advance;
		q.lcReceivedAt = lc;
		q.lcLatestShipmentDate = latestShipment;
		q.lcExpiryDate = lcExpiry;
		q.plannedLoadingDate = loading;
		q.piValidUntil = piValidUntil;
		Instant now = clock.now();
		boolean newlyConfirmed = confirmedAt != null && q.orderStatus != OrderStatus.CONFIRMED;
		q.confirmedAt = confirmedAt;
		q.orderStatus = confirmedAt == null ? OrderStatus.AWAITING_CONFIRMATION : OrderStatus.CONFIRMED;
		q.touch(now);
		quotes.saveAndFlush(q);
		if (newlyConfirmed) {
			activities.save(QuoteActivity.system(q.id, currentUser.id(), "Sipariş onaylandı: " + confirmedAt, now));
		}
		return mapper.detail(q);
	}

	/** The quote stays WON (R3 is unchanged); the order is reported as cancelled. */
	@Transactional
	public QuoteDetail cancel(UUID id, CancelOrderRequest r) {
		if (r.reason() == CancelReason.AUTO_CLOSED) {
			throw ApiException.validation("reason", "Bu neden yalnızca sistem tarafından kullanılır.");
		}
		Quote q = openOrder(id);
		String note = QuoteService.blankToNull(r.note());
		if (r.reason() == CancelReason.OTHER && note == null) {
			throw ApiException.validation("note", "Neden \"Diğer\" seçildiğinde zorunludur.");
		}
		Instant now = clock.now();
		q.orderStatus = OrderStatus.CANCELLED;
		q.cancelledAt = clock.today();
		q.cancelReason = r.reason();
		q.cancelNote = note;
		q.touch(now);
		quotes.saveAndFlush(q);
		activities.save(QuoteActivity.system(q.id, currentUser.id(),
				"Sipariş iptal edildi: " + r.reason() + (note == null ? "" : " - " + note), now));
		return mapper.detail(q);
	}

	/**
	 * Restores an auto-closed order (owner or manager; another rep's quote is a 404): back to AWAITING_CONFIRMATION with
	 * orderRestoredAt = today, so the auto-close clock restarts. The note is required. A manually cancelled order stays
	 * cancelled (409 ORDER_NOT_AUTO_CLOSED).
	 */
	@Transactional
	public QuoteDetail restore(UUID id, RestoreOrderRequest r) {
		Quote q = loader.visible(id);
		String note = QuoteService.blankToNull(r.note());
		if (note == null) {
			throw ApiException.validation("note", "Siparişi yeniden açmak için bir açıklama notu zorunludur.");
		}
		if (q.status != QuoteStatus.WON || q.orderStatus != OrderStatus.CANCELLED || q.cancelReason != CancelReason.AUTO_CLOSED) {
			throw ApiException.conflict("ORDER_NOT_AUTO_CLOSED", "Yalnızca otomatik kapatılan siparişler yeniden açılabilir.");
		}
		Instant now = clock.now();
		q.orderStatus = OrderStatus.AWAITING_CONFIRMATION;
		q.cancelledAt = null;
		q.cancelReason = null;
		q.cancelNote = null;
		q.orderRestoredAt = clock.today();
		q.touch(now);
		quotes.saveAndFlush(q);
		activities.save(QuoteActivity.system(q.id, currentUser.id(), "Otomatik kapatılan sipariş yeniden açıldı: " + note, now));
		return mapper.detail(q);
	}

	/**
	 * WON quotes whose order awaits confirmation, oldest win first. A rep sees own quotes (another rep's id is 403); a
	 * manager sees all and may filter by ownerId. Paged (default 50, max 100 per page).
	 * {@code overdue} = more than {@code order.confirmationAlertDays}.
	 */
	@Transactional(readOnly = true)
	public AwaitingConfirmation awaiting(UUID ownerId, int page, int size) {
		if (ownerId != null && !currentUser.get().isManager() && !ownerId.equals(currentUser.id())) {
			throw ApiException.forbidden();
		}
		Specification<Quote> spec = guard.<Quote>visibleTo("ownerId").and((root, query, cb) -> cb.and(
				cb.equal(root.get("status"), QuoteStatus.WON),
				cb.equal(root.get("orderStatus"), OrderStatus.AWAITING_CONFIRMATION)));
		if (ownerId != null) {
			spec = spec.and((root, query, cb) -> cb.equal(root.get("ownerId"), ownerId));
		}
		Page<Quote> result = quotes.findAll(spec, PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)),
				Sort.by(Sort.Order.asc("wonAt"), Sort.Order.asc("createdAt"), Sort.Order.asc("id"))));
		int alertDays = settings.orderConfirmationAlertDays();
		return new AwaitingConfirmation(alertDays, mapper.awaiting(result.getContent(), alertDays), result.getNumber(),
				result.getSize(), result.getTotalElements());
	}

	// ----------------------------------------------------------------- helpers

	/** A visible WON quote whose order is not cancelled. */
	private Quote openOrder(UUID id) {
		Quote q = loader.visible(id);
		if (q.status != QuoteStatus.WON || q.orderStatus == null) {
			throw QuoteTransitions.invalid(q.status, null, "Yalnızca kazanılan tekliflerin siparişi olur.");
		}
		if (q.orderStatus == OrderStatus.CANCELLED) {
			throw ApiException.conflict("ORDER_CANCELLED", "Sipariş iptal edildi.");
		}
		return q;
	}

	private static void notOlderThanAYear(Violations v, String field, LocalDate date, LocalDate today) {
		if (date != null && date.isBefore(today.minusDays(365))) {
			v.add(field, "En fazla 1 yıl öncesi olabilir.");
		}
	}

	private static void notFuture(Violations v, String field, LocalDate date, LocalDate today) {
		if (date != null && date.isAfter(today)) {
			v.add(field, "Gelecek bir tarih olamaz.");
		}
	}
}
