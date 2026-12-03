package com.wiresales.quote;

import com.wiresales.quote.QuoteQueryService.ListOptions;
import com.wiresales.quote.QuoteDtos.AwaitingConfirmation;
import com.wiresales.quote.QuoteDtos.CancelOrderRequest;
import com.wiresales.quote.QuoteDtos.CloseLostRequest;
import com.wiresales.quote.QuoteDtos.FollowUpLists;
import com.wiresales.quote.QuoteDtos.FollowUpRequest;
import com.wiresales.quote.QuoteDtos.NotQuotedRequest;
import com.wiresales.quote.QuoteDtos.OrderUpdateRequest;
import com.wiresales.quote.QuoteDtos.PrefillResponse;
import com.wiresales.quote.QuoteDtos.QuoteDefaults;
import com.wiresales.quote.QuoteDtos.QuoteDetail;
import com.wiresales.quote.QuoteDtos.QuotePage;
import com.wiresales.quote.QuoteDtos.QuoteRequest;
import com.wiresales.quote.QuoteDtos.QuoteSummaryReport;
import com.wiresales.quote.QuoteDtos.ReopenRequest;
import com.wiresales.quote.QuoteDtos.ReviseRequest;
import com.wiresales.quote.QuoteDtos.ReassignRequest;
import com.wiresales.quote.QuoteDtos.SendRequest;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/quotes")
@Tag(name = "Quotes")
public class QuoteController {

	private static final int MAX_PAGE_SIZE = 100;

	private final QuoteService service;
	private final QuoteWorkflowService workflow;
	private final QuoteQueryService queries;
	private final QuoteRevisionService revisions;
	private final QuoteSummaryService summaries;
	private final QuoteOrderService orders;
	private final PriceHistoryService priceHistory;

	public QuoteController(QuoteService service, QuoteWorkflowService workflow, QuoteQueryService queries,
			QuoteRevisionService revisions, QuoteSummaryService summaries, QuoteOrderService orders,
			PriceHistoryService priceHistory) {
		this.priceHistory = priceHistory;
		this.orders = orders;
		this.service = service;
		this.workflow = workflow;
		this.queries = queries;
		this.revisions = revisions;
		this.summaries = summaries;
	}

	@Operation(summary = "Create a DRAFT quote (owner is always the caller)")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public QuoteDetail create(@Valid @RequestBody QuoteRequest request) {
		return service.create(request);
	}

	@Operation(summary = "Setting-served form defaults: validity, follow-up days, tons per container, place defaults")
	@GetMapping("/defaults")
	public QuoteDefaults defaults() {
		return queries.defaults();
	}

	@Operation(summary = "Pre-fill terms for a new quote from the customer's latest sent quote")
	@GetMapping("/prefill")
	public PrefillResponse prefill(@RequestParam UUID customerId) {
		return queries.prefill(customerId);
	}

	@Operation(summary = "My follow-ups: due (most overdue first), recently expired, and expiring soon (valid for 0 to 3 more days). "
			+ "limit (1 to 100) caps each list; counts always holds the full size of each list")
	@GetMapping("/my-follow-ups")
	public FollowUpLists myFollowUps(@RequestParam(required = false) Integer limit) {
		return queries.myFollowUps(limit);
	}

	@Operation(summary = "Bugün focus list (BE-12): open quotes of the caller in overdue (1 to oldOverdueDays days late), today and thisWeek "
			+ "(each with one reason), plus recentlyExpired and full counts (incl. overdueOld, which is in no list). limit 1 to 100 "
			+ "(default 10) caps each list. ownerId: another rep's list, manager only (403 for a rep)")
	@GetMapping("/my-focus")
	public QuoteDtos.FocusLists myFocus(@RequestParam(required = false) Integer limit, @RequestParam(required = false) UUID ownerId) {
		return queries.myFocus(limit, ownerId);
	}

	@Operation(summary = "My open quotes (DRAFT, SENT, NEGOTIATING), optional status filter, by validUntil ascending unless sort/dir "
			+ "are given. followUp=due, overdue, today, week or overdueOld (the Bugün groups) and expiring=soon filter like My follow-ups. sort: sentAt, validUntil, nextFollowUpDate, "
			+ "customer, tons, status; dir: asc, desc. Max size 100")
	@GetMapping("/my-open")
	public QuotePage myOpen(@RequestParam(required = false) QuoteStatus status,
			@RequestParam(required = false) UUID customerId, @RequestParam(required = false) String q,
			@RequestParam(required = false) String followUp, @RequestParam(required = false) String expiring,
			@RequestParam(required = false) String sort, @RequestParam(required = false) String dir,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
		return queries.myOpen(status, customerId, q, new ListOptions(followUp, expiring, sort, dir), page(page), size(size));
	}

	@Operation(summary = "My quotes in all statuses, newest sent first unless sort/dir are given. Optional status (repeat or comma list), "
			+ "customerId and q (quote number or customer name, case-insensitive). followUp=due|overdue|today|week|overdueOld, expiring=soon, sort: sentAt, "
			+ "validUntil, nextFollowUpDate, customer, tons, status; dir: asc, desc. Superseded revisions only with "
			+ "status=SUPERSEDED. Max size 100")
	@GetMapping("/mine")
	public QuotePage mine(@RequestParam(required = false) List<QuoteStatus> status,
			@RequestParam(required = false) UUID customerId, @RequestParam(required = false) String q,
			@RequestParam(required = false) String followUp, @RequestParam(required = false) String expiring,
			@RequestParam(required = false) String sort, @RequestParam(required = false) String dir,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
		return queries.mine(status, customerId, q, new ListOptions(followUp, expiring, sort, dir), page(page), size(size));
	}

	@Operation(summary = "Team quotes (manager only): all non-superseded quotes, newest sent first unless sort/dir are given; "
			+ "filter by rep, status (repeat or comma list), customer country and sentAt range (sentFrom/sentTo, inclusive), "
			+ "followUp=due|overdue|today|week|overdueOld, expiring=soon. Max size 100")
	@GetMapping("/team")
	public QuotePage team(@RequestParam(required = false) UUID ownerId, @RequestParam(required = false) List<QuoteStatus> status,
			@RequestParam(required = false) String countryCode,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate sentFrom,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate sentTo,
			@RequestParam(required = false) UUID customerId, @RequestParam(required = false) String q,
			@RequestParam(required = false) String followUp, @RequestParam(required = false) String expiring,
			@RequestParam(required = false) String sort, @RequestParam(required = false) String dir,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
		return queries.team(ownerId, status, countryCode, sentFrom, sentTo, customerId, q,
				new ListOptions(followUp, expiring, sort, dir), page(page), size(size));
	}

	@Operation(summary = "Manager summary for a sentAt range (default: current month): per rep counts per status, "
			+ "quoted/won tons, won value per currency, win rate, lost reasons, competitor origins")
	@GetMapping("/summary")
	public QuoteSummaryReport summary(
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		return summaries.summary(from, to);
	}

	@Operation(summary = "WON quotes still awaiting order confirmation, oldest first (a rep sees own, a manager all, ownerId narrows). "
			+ "Paged: page (0-based), size (default 50, max 100); each item says advanceRequired, lcRequired and what is missing")
	@GetMapping("/awaiting-confirmation")
	public AwaitingConfirmation awaitingConfirmation(@RequestParam(required = false) UUID ownerId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
		return orders.awaiting(ownerId, page(page), size(size));
	}

	@Operation(summary = "Last prices panel: last 3 quoted, won and target prices per ton of a customer and category, "
			+ "plus the 90-day country median per currency and Incoterm group")
	@GetMapping("/price-history")
	public PriceHistoryService.PriceHistory priceHistory(@RequestParam UUID customerId,
			@RequestParam QuoteEnums.ProductCategory category) {
		return priceHistory.history(customerId, category);
	}

	@Operation(summary = "Get one quote with lines and activities (404 for another rep's quote)")
	@GetMapping("/{id}")
	public QuoteDetail get(@PathVariable UUID id) {
		return service.get(id);
	}

	@Operation(summary = "Replace the content of an own DRAFT")
	@PutMapping("/{id}")
	public QuoteDetail update(@PathVariable UUID id, @Valid @RequestBody QuoteRequest request) {
		return service.update(id, request);
	}

	@Operation(summary = "Delete an own DRAFT")
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable UUID id) {
		service.delete(id);
	}

	@Operation(summary = "Mark as sent: validates the quote and derives sentAt, validity and the follow-up date")
	@PostMapping("/{id}/send")
	public QuoteDetail send(@PathVariable UUID id, @Valid @RequestBody(required = false) SendRequest request) {
		return workflow.send(id, request == null ? new SendRequest(null, null, null, null) : request);
	}

	@Operation(summary = "Log a follow-up (all outcomes, partial wins, target prices, lost reasons)")
	@PostMapping("/{id}/follow-ups")
	public QuoteDetail followUp(@PathVariable UUID id, @Valid @RequestBody FollowUpRequest request) {
		return workflow.followUp(id, request);
	}

	@Operation(summary = "Close an EXPIRED quote as lost (reason defaults to NO_RESPONSE)")
	@PostMapping("/{id}/close-lost")
	public QuoteDetail closeLost(@PathVariable UUID id, @Valid @RequestBody(required = false) CloseLostRequest request) {
		return workflow.closeAsLost(id, request == null ? new CloseLostRequest(null, null, null, null, null) : request);
	}

	@Operation(summary = "Ertele (BE-13): move the next follow-up date of an own SENT/NEGOTIATING quote without logging a contact. "
			+ "Date within today..validUntil; from the 2nd postponement in a row without a follow-up a short note is required")
	@PatchMapping("/{id}/next-follow-up")
	public QuoteDetail reschedule(@PathVariable UUID id, @Valid @RequestBody QuoteDtos.RescheduleRequest request) {
		return workflow.reschedule(id, request);
	}

	@Operation(summary = "Duplicate any readable quote into a new DRAFT owned by the caller")
	@PostMapping("/{id}/duplicate")
	@ResponseStatus(HttpStatus.CREATED)
	public QuoteDetail duplicate(@PathVariable UUID id) {
		return service.duplicate(id);
	}

	@Operation(summary = "Record PI and received dates on a WON quote; confirms the order when the required dates are in")
	@PatchMapping("/{id}/order")
	public QuoteDetail updateOrder(@PathVariable UUID id, @Valid @RequestBody OrderUpdateRequest request) {
		return orders.update(id, request);
	}

	@Operation(summary = "Cancel the order of a WON quote (the quote stays WON); note required for OTHER")
	@PostMapping("/{id}/order/cancel")
	public QuoteDetail cancelOrder(@PathVariable UUID id, @Valid @RequestBody CancelOrderRequest request) {
		return orders.cancel(id, request);
	}

	@Operation(summary = "Restore an auto-closed order (owner or manager, note required); the auto-close clock restarts today. 409 ORDER_NOT_AUTO_CLOSED otherwise")
	@PostMapping("/{id}/order/restore")
	public QuoteDetail restoreOrder(@PathVariable UUID id, @Valid @RequestBody QuoteDtos.RestoreOrderRequest request) {
		return orders.restore(id, request);
	}

	@Operation(summary = "Mark a DRAFT as not quoted (terminal): reason enum, note required for OTHER")
	@PostMapping("/{id}/not-quoted")
	public QuoteDetail notQuoted(@PathVariable UUID id, @Valid @RequestBody NotQuotedRequest request) {
		return workflow.notQuoted(id, request);
	}

	@Operation(summary = "Revise a SENT, NEGOTIATING or recently EXPIRED quote: new revision (SENT), previous one SUPERSEDED")
	@PostMapping("/{id}/revise")
	@ResponseStatus(HttpStatus.CREATED)
	public QuoteDetail revise(@PathVariable UUID id, @Valid @RequestBody ReviseRequest request) {
		return revisions.revise(id, request);
	}

	@Operation(summary = "Reopen a WON or LOST quote to NEGOTIATING (manager only, note required)")
	@PostMapping("/{id}/reopen")
	public QuoteDetail reopen(@PathVariable UUID id, @Valid @RequestBody ReopenRequest request) {
		return revisions.reopen(id, request);
	}

	@Operation(summary = "Reassign one quote to another active user (manager only)")
	@PostMapping("/{id}/reassign")
	public QuoteDetail reassign(@PathVariable UUID id, @Valid @RequestBody ReassignRequest request) {
		return service.reassign(id, request.ownerId());
	}

	private static int page(int page) {
		return Math.max(0, page);
	}

	private static int size(int size) {
		return Math.min(MAX_PAGE_SIZE, Math.max(1, size));
	}
}
