package com.wiresales.quote;

import com.wiresales.quote.PriceApproval.Status;
import com.wiresales.quote.QuoteDtos.CustomerRef;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Bodies of the price approval endpoints. Prices per ton are strings. */
public final class PriceApprovalDtos {

	private PriceApprovalDtos() {
	}

	/** A unit price (the unit of the quote line) the rep wants to quote instead of the line's current price. */
	public record ProposedPrice(@NotNull UUID quoteLineId, @NotNull BigDecimal unitPrice) {
	}

	public record ApprovalRequest(@NotBlank @Size(max = 500) String reason, @Size(max = 500) String competitorInfo,
			@Valid List<ProposedPrice> proposedPrices) {
	}

	public record DecisionRequest(@Size(max = 500) String note) {
	}

	/**
	 * One below-floor line at request time. {@code belowFloor}: the requested price is under the floor. The last won
	 * price (null: this customer has no earlier won line of the same product category) is per ton in its own currency.
	 */
	public record ApprovalLineResponse(int lineNo, String pricePerTon, String listPricePerTon, String floorPricePerTon,
			String discountPct, QuoteEnums.ProductCategory productCategory, boolean belowFloor, String lastWonPricePerTon,
			QuoteEnums.Currency lastWonCurrency, LocalDate lastWonAt) {
	}

	/** One page of approvals; same envelope as {@code QuoteDtos.QuotePage}. */
	public record ApprovalPage(List<ApprovalResponse> items, int page, int size, long totalItems) {
	}

	/**
	 * A request with the facts a manager decides on (BE-18). {@code maxDiscountPct} / {@code maxDiscountPerTon} /
	 * {@code belowFloor} describe the line with the largest discount against the list price stored on the request;
	 * {@code paymentTerms} is a short Turkish text from the quote ("%30 peşin + CAD"); {@code customerWonTons12m} is
	 * "0" when the customer has no win in the last 12 months.
	 */
	public record ApprovalResponse(UUID id, UUID quoteId, String quoteNo, int revisionNo, CustomerRef customer,
			UUID requestedBy, String requestedByName, Status status, String reason, String competitorInfo, UUID decidedBy,
			String decidedByName, Instant decidedAt, String decisionNote, Instant createdAt,
			List<ApprovalLineResponse> lines, QuoteEnums.Currency currency, String quoteTotal, String totalTons,
			boolean tonsIncomplete, String maxDiscountPct, String maxDiscountPerTon, boolean belowFloor,
			String paymentTerms, Integer advancePercent, QuoteEnums.BalanceMethod balanceMethod,
			QuoteEnums.Incoterm incoterm, String customerWonTons12m, boolean customerWonTonsIncomplete) {
	}
}
