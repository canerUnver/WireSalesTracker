package com.wiresales.quote;

import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.CancelReason;
import com.wiresales.quote.QuoteEnums.OrderStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Daily auto-close of stale orders (docs/features/order-auto-close.md). An order that awaits confirmation, has no
 * advance and no L/C date, and whose clock (max of wonAt, piDate, orderRestoredAt, plus the setting days, not before
 * the start date) ran out becomes CANCELLED with reason AUTO_CLOSED; the quote stays WON. Idempotent: a closed order no
 * longer matches and every order is re-checked inside its own transaction chunk. Runs as the SYSTEM actor.
 */
@Service
public class QuoteOrderAutoCloseService {

	private static final Logger log = LoggerFactory.getLogger(QuoteOrderAutoCloseService.class);
	private static final int BATCH = 500;

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final QuoteSettings settings;
	private final BusinessClock clock;
	private final TransactionTemplate tx;

	public QuoteOrderAutoCloseService(QuoteRepository quotes, QuoteActivityRepository activities, QuoteSettings settings,
			BusinessClock clock, TransactionTemplate tx) {
		this.quotes = quotes;
		this.activities = activities;
		this.settings = settings;
		this.clock = clock;
		this.tx = tx;
	}

	/** Returns the number of orders closed by this run. */
	public int closeStale() {
		LocalDate today = clock.today();
		LocalDate startDate = settings.autoCloseStartDate();
		if (today.isBefore(startDate)) {
			return 0;
		}
		int days = settings.autoCloseDays();
		// wonAt is the earliest possible clock start, so a later wonAt can never be due yet.
		List<UUID> ids = quotes.findAutoCloseCandidates(today.minusDays(days));
		int closed = 0;
		for (int from = 0; from < ids.size(); from += BATCH) {
			List<UUID> chunk = ids.subList(from, Math.min(ids.size(), from + BATCH));
			try {
				Integer n = tx.execute(status -> closeChunk(chunk, today, days, startDate));
				closed += n == null ? 0 : n;
			}
			catch (OptimisticLockingFailureException e) {
				// A rep changed an order at the same moment; the next run picks it up if it is still due.
				log.warn("An order changed during auto-close, batch skipped until the next run");
			}
		}
		return closed;
	}

	private int closeChunk(List<UUID> chunk, LocalDate today, int days, LocalDate startDate) {
		int closed = 0;
		Instant now = clock.now();
		for (Quote q : quotes.findAllById(chunk)) {
			if (q.status != QuoteEnums.QuoteStatus.WON || q.orderStatus != OrderStatus.AWAITING_CONFIRMATION) {
				continue;
			}
			LocalDate due = QuoteOrderRules.autoCloseOn(q.wonAt, q.piDate, q.orderRestoredAt, q.advanceReceivedAt,
					q.lcReceivedAt, days, startDate);
			if (due == null || today.isBefore(due)) {
				continue;
			}
			q.orderStatus = OrderStatus.CANCELLED;
			q.cancelReason = CancelReason.AUTO_CLOSED;
			q.cancelledAt = today;
			q.cancelNote = null;
			q.touch(now);
			quotes.save(q);
			LocalDate clockStart = q.wonAt;
			for (LocalDate d : new LocalDate[] { q.piDate, q.orderRestoredAt }) {
				if (d != null && d.isAfter(clockStart)) {
					clockStart = d;
				}
			}
			long idle = ChronoUnit.DAYS.between(clockStart, today);
			activities.save(QuoteActivity.system(q.id, null,
					"Sipariş otomatik kapatıldı: " + idle + " gün boyunca avans/akreditif kaydı girilmedi.", now));
			closed++;
		}
		return closed;
	}
}
