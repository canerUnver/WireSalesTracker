package com.wiresales.quote;

import com.wiresales.common.BusinessClock;
import com.wiresales.customer.Customer;
import com.wiresales.customer.CustomerRepository;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.user.AppUser;
import com.wiresales.user.OpenQuoteReassigner;
import com.wiresales.user.UserRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The real {@link OpenQuoteReassigner} used by user deactivation (contract in auth-and-roles.md) and by the manager's
 * "reassign customer" action. Only DRAFT, SENT and NEGOTIATING quotes move; WON, LOST, EXPIRED and SUPERSEDED keep their
 * owner for history and reports.
 */
@Component
public class QuoteReassigner implements OpenQuoteReassigner {

	private static final List<QuoteStatus> OPEN = List.of(QuoteStatus.DRAFT, QuoteStatus.SENT, QuoteStatus.NEGOTIATING);

	private final QuoteRepository quotes;
	private final QuoteActivityRepository activities;
	private final CustomerRepository customers;
	private final UserRepository users;
	private final BusinessClock clock;

	public QuoteReassigner(QuoteRepository quotes, QuoteActivityRepository activities, CustomerRepository customers,
			UserRepository users, BusinessClock clock) {
		this.quotes = quotes;
		this.activities = activities;
		this.customers = customers;
		this.users = users;
		this.clock = clock;
	}

	@Override
	@Transactional(readOnly = true)
	public int countOpen(UUID userId) {
		return (int) quotes.countByOwnerIdAndStatusIn(userId, OPEN);
	}

	/**
	 * Deactivation: moves every customer owned by {@code fromUserId} (with its open quotes), then any remaining open
	 * quote the user still owns (e.g. a manager's quote on someone else's customer). Joins the caller's transaction:
	 * deactivation and reassignment commit or roll back together. Returns the number of quotes moved.
	 */
	@Override
	@Transactional
	public int reassignOpen(UUID fromUserId, UUID toUserId, UUID actorUserId) {
		Map<UUID, String> names = new HashMap<>();
		Instant now = clock.now();
		int moved = 0;
		for (Customer customer : customers.findByOwnerId(fromUserId)) {
			moved += moveCustomer(customer, toUserId, actorUserId, "kullanıcı devre dışı bırakıldı", names, now);
		}
		for (Quote quote : quotes.findByOwnerIdAndStatusIn(fromUserId, OPEN)) {
			moveQuote(quote, toUserId, actorUserId, "kullanıcı devre dışı bırakıldı", names, now);
			moved++;
		}
		return moved;
	}

	/**
	 * Moves one customer and ALL its open quotes (whoever owns them) to the new owner, one REASSIGN activity per moved
	 * quote. Returns the number of quotes moved. Runs in the caller's transaction.
	 */
	@Transactional
	public int reassignCustomer(Customer customer, UUID toUserId, UUID actorUserId) {
		return moveCustomer(customer, toUserId, actorUserId, "müşteri devredildi", new HashMap<>(), clock.now());
	}

	private int moveCustomer(Customer customer, UUID toUserId, UUID actor, String reason, Map<UUID, String> names,
			Instant now) {
		customer.reassignTo(toUserId, actor, now);
		customers.save(customer);
		int moved = 0;
		for (Quote quote : quotes.findByCustomerIdAndStatusIn(customer.getId(), OPEN)) {
			if (!quote.ownerId.equals(toUserId)) {
				moveQuote(quote, toUserId, actor, reason, names, now);
				moved++;
			}
		}
		return moved;
	}

	private void moveQuote(Quote quote, UUID toUserId, UUID actor, String reason, Map<UUID, String> names, Instant now) {
		String note = "Devredildi: " + name(quote.ownerId, names) + " -> " + name(toUserId, names) + " (" + reason + ")";
		quote.ownerId = toUserId;
		quote.touch(now);
		quotes.save(quote);
		activities.save(QuoteActivity.reassign(quote.id, actor, note, now));
	}

	private String name(UUID userId, Map<UUID, String> cache) {
		return cache.computeIfAbsent(userId, id -> users.findById(id).map(AppUser::getFullName).orElse("bilinmiyor"));
	}
}
