package com.wiresales.quote;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteDtos.Badges;
import com.wiresales.quote.QuoteEnums.OrderStatus;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Counts for the navigation badges, so the app does not load whole lists for a number. */
@Service
public class BadgeService {

	private static final List<QuoteStatus> LIVE = List.of(QuoteStatus.SENT, QuoteStatus.NEGOTIATING);

	private final QuoteRepository quotes;
	private final PriceApprovalRepository approvals;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public BadgeService(QuoteRepository quotes, PriceApprovalRepository approvals, CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.quotes = quotes;
		this.approvals = approvals;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/**
	 * dueFollowUps: the caller's own SENT/NEGOTIATING quotes with a follow-up date on or before today (the same rule as
	 * the "due" list of my-follow-ups; "own" applies to managers too). Managers only (null for a rep):
	 * pendingApprovals = PENDING price approvals; teamOverdueFollowUps = SENT/NEGOTIATING quotes of everybody whose
	 * follow-up date is before today (the follow-up discipline report's "overdue" rule);
	 * teamAwaitingConfirmation = WON quotes of everybody whose order awaits confirmation.
	 */
	@Transactional(readOnly = true)
	public Badges badges() {
		UUID me = currentUser.id();
		LocalDate today = clock.today();
		Specification<Quote> due = (root, query, cb) -> cb.and(cb.equal(root.get("ownerId"), me),
				root.get("status").in(LIVE), cb.lessThanOrEqualTo(root.get("nextFollowUpDate"), today));
		if (!currentUser.isManager()) {
			return new Badges(quotes.count(due), null, null, null);
		}
		Specification<Quote> teamOverdue = (root, query, cb) -> cb.and(root.get("status").in(LIVE),
				cb.lessThan(root.get("nextFollowUpDate"), today));
		Specification<Quote> teamAwaiting = (root, query, cb) -> cb.and(cb.equal(root.get("status"), QuoteStatus.WON),
				cb.equal(root.get("orderStatus"), OrderStatus.AWAITING_CONFIRMATION));
		return new Badges(quotes.count(due), approvals.countByStatus(PriceApproval.Status.PENDING),
				quotes.count(teamOverdue), quotes.count(teamAwaiting));
	}
}
