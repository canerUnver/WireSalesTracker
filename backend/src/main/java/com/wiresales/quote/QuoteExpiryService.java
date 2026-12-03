package com.wiresales.quote;

import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Daily auto-expiry: SENT/NEGOTIATING quotes with {@code validUntil < today} become EXPIRED. Idempotent: an expired
 * quote no longer matches, and each quote is re-checked inside its own transaction. Runs as the SYSTEM actor, so the
 * activities have {@code userId = null}.
 */
@Service
public class QuoteExpiryService {

	private static final Logger log = LoggerFactory.getLogger(QuoteExpiryService.class);

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final BusinessClock clock;
	private final TransactionTemplate tx;

	public QuoteExpiryService(QuoteRepository quotes, QuoteActivityRepository activities, BusinessClock clock,
			TransactionTemplate tx) {
		this.quotes = quotes;
		this.activities = activities;
		this.clock = clock;
		this.tx = tx;
	}

	/** Returns the number of quotes expired by this run. */
	public int expireOverdue() {
		LocalDate today = clock.today();
		List<UUID> ids = tx.execute(status -> quotes
				.findByStatusInAndValidUntilBefore(List.of(QuoteStatus.SENT, QuoteStatus.NEGOTIATING), today).stream()
				.map(Quote::getId).toList());
		int expired = 0;
		for (UUID id : ids == null ? List.<UUID>of() : ids) {
			try {
				if (Boolean.TRUE.equals(tx.execute(status -> expireOne(id, today)))) {
					expired++;
				}
			}
			catch (OptimisticLockingFailureException e) {
				// A rep changed the quote at the same moment; the next run picks it up if it is still overdue.
				log.warn("Quote {} changed during auto-expiry, skipped", id);
			}
		}
		return expired;
	}

	private boolean expireOne(UUID id, LocalDate today) {
		Quote q = quotes.findById(id).orElse(null);
		if (q == null || !q.status.isLive() || q.validUntil == null || !q.validUntil.isBefore(today)) {
			return false;
		}
		Instant now = clock.now();
		QuoteStatus from = q.status;
		q.status = QuoteStatus.EXPIRED;
		if (q.missedAt == null) {
			q.missedAt = today;
		}
		q.nextFollowUpDate = null;
		q.touch(now);
		quotes.save(q);
		// Assumption: both a STATUS_CHANGE row (every status change gets one) and the SYSTEM "Otomatik olarak süresi doldu" row.
		activities.save(QuoteActivity.statusChange(q.id, null, from, QuoteStatus.EXPIRED, null, now));
		activities.save(QuoteActivity.system(q.id, null, "Otomatik olarak süresi doldu", now));
		return true;
	}
}
