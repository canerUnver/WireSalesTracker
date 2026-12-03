package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.ActivityType;
import com.wiresales.quote.QuoteEnums.BalanceMethod;
import com.wiresales.quote.QuoteEnums.CancelReason;
import com.wiresales.quote.QuoteEnums.OrderStatus;
import com.wiresales.quote.QuoteEnums.Coating;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.FollowUpChannel;
import com.wiresales.quote.QuoteEnums.FollowUpOutcome;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.InquirySource;
import com.wiresales.quote.QuoteEnums.NotQuotedReason;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.quote.QuoteEnums.Unit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Request and response bodies of the quote endpoints. Amounts and quantities in responses are strings (never JSON
 * floats). Totals, tons and dates sent by a client are ignored: unknown JSON properties are dropped.
 */
public final class QuoteDtos {

	private QuoteDtos() {
	}

	static String str(BigDecimal value) {
		return value == null ? null : value.toPlainString();
	}

	// ---------------------------------------------------------------- requests

	public record LineRequest(
			@NotNull ProductCategory productCategory,
			Coating coating,
			BigDecimal diameterMm,
			Integer zincGsm,
			@Size(max = 30) String aperture,
			@Size(max = 50) String panelOrRollSize,
			@Size(max = 300) String specification,
			@NotNull Unit unit,
			@NotNull BigDecimal quantity,
			@NotNull BigDecimal unitPrice,
			BigDecimal unitWeightKg,
			@Pattern(regexp = "[A-Za-z]{2}", message = "İki harfli ülke kodu olmalıdır") String meltCountry) {

		public LineRequest(ProductCategory productCategory, Coating coating, BigDecimal diameterMm, Integer zincGsm,
				String aperture, String panelOrRollSize, String specification, Unit unit, BigDecimal quantity,
				BigDecimal unitPrice, BigDecimal unitWeightKg) {
			this(productCategory, coating, diameterMm, zincGsm, aperture, panelOrRollSize, specification, unit, quantity,
					unitPrice, unitWeightKg, null);
		}
	}

	/**
	 * Create or replace a DRAFT. {@code ownerId}, {@code status}, totals and dates are not part of the request. On
	 * update, {@code version} (from the last response) is optional; when sent and stale the request returns 409.
	 */
	public record QuoteRequest(
			@NotNull UUID customerId,
			Currency currency,
			Incoterm incoterm,
			@Size(max = 100) String namedPlace,
			LocalDate freightValidUntil,
			Integer advancePercent,
			BalanceMethod balanceMethod,
			@Size(max = 300) String paymentNote,
			Integer leadTimeWeeksMin,
			Integer leadTimeWeeksMax,
			String note,
			@Valid @Size(max = 100, message = "En fazla 100 satır olabilir.") List<LineRequest> lines,
			Integer version,
			@Size(max = 20) String relatedQuoteNo,
			LocalDate inquiryReceivedAt,
			InquirySource source,
			@Size(max = 100) String sourceDetail) {
	}

	/**
	 * Revise a SENT, NEGOTIATING or recently EXPIRED quote: the quote fields and lines of {@link QuoteRequest} (the
	 * customer is fixed) plus the send fields of {@link SendRequest}. Nothing is defaulted from the previous revision
	 * except {@code relatedQuoteNo}, which is kept when omitted.
	 */
	public record ReviseRequest(
			Currency currency,
			Incoterm incoterm,
			@Size(max = 100) String namedPlace,
			LocalDate freightValidUntil,
			Integer advancePercent,
			BalanceMethod balanceMethod,
			@Size(max = 300) String paymentNote,
			Integer leadTimeWeeksMin,
			Integer leadTimeWeeksMax,
			String note,
			@Valid @Size(max = 100, message = "En fazla 100 satır olabilir.") List<LineRequest> lines,
			@Size(max = 20) String relatedQuoteNo,
			LocalDate sentAt,
			Integer validityDays,
			LocalDate validUntil,
			LocalDate nextFollowUpDate) {

		QuoteRequest toQuoteRequest(UUID customerId, String relatedQuoteNo) {
			return new QuoteRequest(customerId, currency, incoterm, namedPlace, freightValidUntil, advancePercent,
					balanceMethod, paymentNote, leadTimeWeeksMin, leadTimeWeeksMax, note, lines, null, relatedQuoteNo, null, null,
					null);
		}
	}

	/** DRAFT to NOT_QUOTED. {@code note} is required when the reason is OTHER. */
	public record NotQuotedRequest(@NotNull NotQuotedReason reason, @Size(max = 500) String note) {
	}

	/** Manager reopen of a WON or LOST quote. {@code note} is required; {@code validUntil} is optional. */
	public record ReopenRequest(@Size(max = 1000) String note, LocalDate validUntil) {
	}

	/** All optional. sentAt defaults to today; give validityDays or validUntil, not necessarily both. */
	public record SendRequest(LocalDate sentAt, Integer validityDays, LocalDate validUntil, LocalDate nextFollowUpDate) {
	}

	public record TargetPriceInput(@NotNull UUID quoteLineId, @NotNull BigDecimal targetPrice) {
	}

	public record WonQuantityInput(@NotNull UUID quoteLineId, @NotNull BigDecimal wonQuantity) {
	}

	/** Final agreed price per unit of one line (same unit and currency as the quoted price), on ACCEPTED. */
	public record FinalPriceInput(@NotNull UUID quoteLineId, @NotNull BigDecimal finalUnitPrice) {
	}

	public record FollowUpRequest(
			@NotNull FollowUpChannel channel,
			@NotNull FollowUpOutcome outcome,
			@Size(max = 1000) String note,
			LocalDate nextFollowUpDate,
			@Valid List<TargetPriceInput> targetPrices,
			@Valid List<WonQuantityInput> wonQuantities,
			@Size(max = 50) String orderReference,
			LostReason lostReason,
			@Size(max = 500) String lostNote,
			CompetitorOrigin competitorOrigin,
			BigDecimal competitorPrice,
			@Valid List<FinalPriceInput> finalUnitPrices,
			UUID tradeMeasureId,
			LocalDate contactedOn) {

		public FollowUpRequest(FollowUpChannel channel, FollowUpOutcome outcome, String note, LocalDate nextFollowUpDate,
				List<TargetPriceInput> targetPrices, List<WonQuantityInput> wonQuantities, String orderReference,
				LostReason lostReason, String lostNote, CompetitorOrigin competitorOrigin, BigDecimal competitorPrice,
				List<FinalPriceInput> finalUnitPrices) {
			this(channel, outcome, note, nextFollowUpDate, targetPrices, wonQuantities, orderReference, lostReason, lostNote,
					competitorOrigin, competitorPrice, finalUnitPrices, null, null);
		}
	}

	/**
	 * "Ertele" (BE-13): moves the next follow-up date without logging a contact. {@code version} (optional) is the one of the
	 * last response; when stale the request is a 409. {@code note} is the short reason, required from the 2nd postponement
	 * in a row without a logged follow-up (Q87).
	 */
	public record RescheduleRequest(@NotNull LocalDate nextFollowUpDate, Integer version, @Size(max = 500) String note) {
	}

	/** "Close as lost" on an EXPIRED quote. lostReason defaults to NO_RESPONSE. */
	public record CloseLostRequest(
			LostReason lostReason,
			@Size(max = 500) String lostNote,
			CompetitorOrigin competitorOrigin,
			BigDecimal competitorPrice,
			@Size(max = 1000) String note,
			UUID tradeMeasureId) {

		public CloseLostRequest(LostReason lostReason, String lostNote, CompetitorOrigin competitorOrigin,
				BigDecimal competitorPrice, String note) {
			this(lostReason, lostNote, competitorOrigin, competitorPrice, note, null);
		}
	}

	public record ReassignRequest(@NotNull UUID ownerId) {
	}

	// --------------------------------------------------------------- responses

	public record CustomerRef(UUID id, String name, String countryCode) {
	}

	/** {@code active=false} lets the app show "(inactive)" next to the name. */
	public record OwnerRef(UUID id, String fullName, boolean active) {
	}

	public record LineResponse(UUID id, int lineNo, ProductCategory productCategory, Coating coating, String diameterMm,
			Integer zincGsm, String aperture, String panelOrRollSize, String specification, Unit unit, String quantity,
			String unitPrice, String unitWeightKg, String estimatedTons, boolean tonsUnknown, String lineTotal,
			String wonQuantity, String wonTons, String wonValue, String finalUnitPrice, String pricePerTon,
			String listPricePerTon, String floorPricePerTon, String discountPct, boolean belowFloor,
			String listCheckSkipped, String floorApproval, String wonPricePerTon, String meltCountry) {
	}

	/** Link to another quote (or revision) in a detail: the revision history and the related-quote links. */
	public record QuoteLink(UUID id, String quoteNo, int revisionNo, QuoteStatus status) {
	}

	public record TargetPriceResponse(UUID quoteLineId, String targetPrice) {
	}

	/** {@code userId} and {@code userName} are null for the SYSTEM actor; the app shows "System". */
	public record ActivityResponse(UUID id, ActivityType type, UUID userId, String userName, FollowUpChannel channel,
			FollowUpOutcome outcome, QuoteStatus fromStatus, QuoteStatus toStatus, String note, Instant createdAt,
			List<TargetPriceResponse> targetPrices, LocalDate contactedOn, LocalDate fromDate, LocalDate toDate) {
	}

	/** One row of a list. Same shape for My follow-ups, My open quotes and Team quotes. */
	public record QuoteSummary(UUID id, String quoteNo, int revisionNo, QuoteStatus status, CustomerRef customer,
			OwnerRef owner, Currency currency, Incoterm incoterm, String namedPlace, boolean freightIncluded,
			boolean freightExpired, String quoteTotal, String totalTons, boolean tonsIncomplete,
			String containerEstimate, LocalDate sentAt, LocalDate validUntil, LocalDate nextFollowUpDate,
			Integer daysOverdue, Integer daysLeft, ProductSummary productSummary) {
	}

	/** First line's category and specification; moreLines = number of further lines (0 for a one-line quote). */
	public record ProductSummary(ProductCategory category, String specification, int moreLines) {
	}

	public record QuoteDetail(UUID id, String quoteNo, int revisionNo, QuoteStatus status, CustomerRef customer,
			OwnerRef owner, Currency currency, Incoterm incoterm, String namedPlace, boolean freightIncluded,
			LocalDate freightValidUntil, boolean freightExpired, Integer advancePercent, BalanceMethod balanceMethod,
			String paymentNote, Integer leadTimeWeeksMin, Integer leadTimeWeeksMax, LocalDate sentAt,
			Integer validityDays, LocalDate validUntil, LocalDate nextFollowUpDate, String totalTons,
			boolean tonsIncomplete, String containerEstimate, String quoteTotal, String wonTotalTons,
			Boolean wonTonsIncomplete, String wonTotal, LostReason lostReason, String lostNote,
			CompetitorOrigin competitorOrigin, String competitorPrice, String orderReference, String note,
			LocalDate wonAt, LocalDate missedAt, UUID sourceQuoteId, Instant createdAt, Instant updatedAt, int version,
			List<LineResponse> lines, List<ActivityResponse> activities, String relatedQuoteNo, QuoteLink relatedTo,
			List<QuoteLink> relatedBy, List<QuoteLink> revisions, LocalDate inquiryReceivedAt, InquirySource source,
			String sourceDetail, NotQuotedReason notQuotedReason, String notQuotedNote, OrderInfo order,
			boolean priceListChanged, UUID tradeMeasureId, com.wiresales.trade.TradeDtos.CountryRuleResponse countryRule,
			List<com.wiresales.trade.TradeDtos.TradeMeasureResponse> tradeMeasures,
			List<com.wiresales.trade.TradeDtos.Warning> warnings,
			int consecutivePostpones) {
	}

	/**
	 * Order confirmation of a WON quote. {@code advanceRequired} / {@code lcRequired} say which received dates the
	 * confirmation rule waits for (advance if advancePercent > 0, L/C if the balance method is an L/C).
	 */
	public record OrderInfo(OrderStatus orderStatus, String piNo, LocalDate piDate, LocalDate advanceReceivedAt,
			LocalDate lcReceivedAt, LocalDate confirmedAt, LocalDate cancelledAt, CancelReason cancelReason,
			String cancelNote, boolean advanceRequired, boolean lcRequired, LocalDate lcLatestShipmentDate,
			LocalDate lcExpiryDate, LocalDate plannedLoadingDate, LocalDate piValidUntil, LocalDate orderRestoredAt,
			LocalDate autoCloseOn, boolean autoClosingSoon) {
	}

	/**
	 * PATCH of the order: null = unchanged, blank piNo clears it. Dates must not be in the future (the received dates)
	 * and follow the rules in docs/features/date-rules.md. {@code piValidUntil} defaults to piDate + 7 days.
	 */
	public record OrderUpdateRequest(@Size(max = 50) String piNo, LocalDate piDate, LocalDate advanceReceivedAt,
			LocalDate lcReceivedAt, LocalDate lcLatestShipmentDate, LocalDate lcExpiryDate, LocalDate plannedLoadingDate,
			LocalDate piValidUntil) {
	}

	/** {@code note} is required when the reason is OTHER. */
	/** Restore of an auto-closed order; the note is required. */
	public record RestoreOrderRequest(@Size(max = 500) String note) {
	}

	public record CancelOrderRequest(@NotNull CancelReason reason, @Size(max = 500) String note) {
	}

	/** One WON quote still waiting for its confirmation. {@code overdue}: more than the alert days since the win. */
	public record AwaitingOrder(UUID id, String quoteNo, int revisionNo, CustomerRef customer, OwnerRef owner,
			Currency currency, String wonTotal, String wonTotalTons, boolean wonTonsIncomplete, LocalDate wonAt,
			int daysSinceWon, boolean overdue, String piNo, LocalDate piDate, LocalDate advanceReceivedAt,
			LocalDate lcReceivedAt, Integer advancePercent, BalanceMethod balanceMethod, boolean advanceRequired,
			boolean lcRequired, List<String> missing, LocalDate autoCloseOn, boolean autoClosingSoon) {
	}

	/**
	 * Page of awaiting orders. {@code missing} per order lists what is still missing: PROFORMA (no PI date), ADVANCE
	 * (advance required, not received), LC (L/C required, not received).
	 */
	public record AwaitingConfirmation(int alertDays, List<AwaitingOrder> items, int page, int size, long totalItems) {
	}

	public record QuotePage(List<QuoteSummary> items, int page, int size, long totalItems) {
	}

	/** Navigation badge counts; pendingApprovals and the two team counts are null for a rep. */
	public record Badges(long dueFollowUps, Long pendingApprovals, Long teamOverdueFollowUps,
			Long teamAwaitingConfirmation) {
	}

	/** Full size of each follow-up list, also when `limit` cut the lists. */
	public record FollowUpCounts(long due, long expiringSoon, long recentlyExpired) {
	}

	public record FollowUpLists(List<QuoteSummary> due, List<QuoteSummary> recentlyExpired, List<QuoteSummary> expiringSoon,
			FollowUpCounts counts) {
	}

	/** Pre-fill for a new quote once a customer is picked. Fields are null when there is no earlier quote. */
	public record PrefillResponse(UUID customerId, UUID basedOnQuoteId, String basedOnQuoteNo, Currency currency, Incoterm incoterm,
			String namedPlace, Integer advancePercent, BalanceMethod balanceMethod, String paymentNote,
			Map<String, String> defaultPlaces) {
	}

	/** Setting-served form defaults. */
	/** {@code maxBackdateDays}: how far back sentAt and contactedOn may be (setting quote.maxBackdateDays). */
	public record QuoteDefaults(int defaultValidityDays, int followUpBusinessDays, String tonsPerContainer,
			Map<String, String> defaultPlaces, int maxBackdateDays) {
	}

	// ----------------------------------------------------------------- Bugün focus list (BE-12)

	/**
	 * Why a quote is in the focus list. code: OVERDUE, FOLLOW_UP_TODAY, FOLLOW_UP_ON, EXPIRES_TODAY, EXPIRES_ON, EXPIRED.
	 * days: days late (OVERDUE), days since expiry (EXPIRED), days until {@code date} (the *_ON codes), else 0. date: the
	 * follow-up date or the validity end the reason is about.
	 */
	public record FocusReason(String code, int days, LocalDate date) {
	}

	/** The fields of QuoteSummary (flat) plus what the Bugün line needs: {@code version} (for Ertele), the reason and the postpone streak. */
	public record FocusItem(UUID id, String quoteNo, int revisionNo, QuoteStatus status, CustomerRef customer,
			OwnerRef owner, Currency currency, Incoterm incoterm, String namedPlace, boolean freightIncluded,
			boolean freightExpired, String quoteTotal, String totalTons, boolean tonsIncomplete, String containerEstimate,
			LocalDate sentAt, LocalDate validUntil, LocalDate nextFollowUpDate, Integer daysOverdue, Integer daysLeft,
			ProductSummary productSummary, int version, FocusReason reason, int consecutivePostpones) {

		static FocusItem of(QuoteSummary s, int version, FocusReason reason, int postpones) {
			return new FocusItem(s.id(), s.quoteNo(), s.revisionNo(), s.status(), s.customer(), s.owner(), s.currency(),
					s.incoterm(), s.namedPlace(), s.freightIncluded(), s.freightExpired(), s.quoteTotal(), s.totalTons(),
					s.tonsIncomplete(), s.containerEstimate(), s.sentAt(), s.validUntil(), s.nextFollowUpDate(), s.daysOverdue(),
					s.daysLeft(), s.productSummary(), version, reason, postpones);
		}
	}

	/** Full size of each group, also when {@code limit} cut the lists. overdueOld belongs to no list. */
	public record FocusCounts(long overdue, long today, long thisWeek, long overdueOld, long recentlyExpired) {
	}

	public record FocusLists(List<FocusItem> overdue, List<FocusItem> today, List<FocusItem> thisWeek,
			List<FocusItem> recentlyExpired, FocusCounts counts, int oldOverdueDays, LocalDate weekEnd) {
	}

	// ----------------------------------------------------------------- manager summary

	public record SummaryTons(String tons, boolean incomplete) {
	}

	public record SummaryMoney(Currency currency, String value) {
	}

	public record SummaryCount<T>(T key, int count) {
	}

	/** One rep (or the overall row). {@code winRate} = WON / (WON + LOST + EXPIRED), null without decided quotes. */
	public record RepSummary(UUID repId, String repName, boolean active, Map<QuoteStatus, Integer> countByStatus,
			SummaryTons quotedTons, SummaryTons wonTons, List<SummaryMoney> wonValue, String winRate,
			List<SummaryCount<LostReason>> lostReasons, List<SummaryCount<CompetitorOrigin>> competitorOrigins) {
	}

	public record QuoteSummaryReport(LocalDate from, LocalDate to, RepSummary overall, List<RepSummary> reps) {
	}
}
