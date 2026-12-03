package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.BalanceMethod;
import com.wiresales.quote.QuoteEnums.CancelReason;
import com.wiresales.quote.QuoteEnums.OrderStatus;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.InquirySource;
import com.wiresales.quote.QuoteEnums.NotQuotedReason;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A quote (one revision). State is package-visible: only the quote services change it, and they keep the computed
 * fields (totals, tons, container estimate) in sync through {@link #recalculate}.
 */
@Entity
@Table(name = "quote")
public class Quote {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "quote_no", nullable = false, length = 20)
	String quoteNo;

	@Column(name = "revision_no", nullable = false)
	int revisionNo = 1;

	@Column(name = "customer_id", nullable = false)
	UUID customerId;

	@Column(name = "owner_id", nullable = false)
	UUID ownerId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	QuoteStatus status = QuoteStatus.DRAFT;

	@Enumerated(EnumType.STRING)
	@Column(length = 3)
	Currency currency;

	@Enumerated(EnumType.STRING)
	@Column(length = 3)
	Incoterm incoterm;

	@Column(name = "named_place", length = 100)
	String namedPlace;

	/** Computed from the Incoterm. */
	@Column(name = "freight_included", nullable = false)
	boolean freightIncluded;

	@Column(name = "freight_valid_until")
	LocalDate freightValidUntil;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "advance_percent")
	Integer advancePercent;

	@Enumerated(EnumType.STRING)
	@Column(name = "balance_method", length = 30)
	BalanceMethod balanceMethod;

	@Column(name = "payment_note", length = 300)
	String paymentNote;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "lead_time_weeks_min")
	Integer leadTimeWeeksMin;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "lead_time_weeks_max")
	Integer leadTimeWeeksMax;

	@Column(name = "sent_at")
	LocalDate sentAt;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "validity_days")
	Integer validityDays;

	@Column(name = "valid_until")
	LocalDate validUntil;

	@Column(name = "next_follow_up_date")
	LocalDate nextFollowUpDate;

	@Column(name = "total_tons", nullable = false, precision = 12, scale = 3)
	BigDecimal totalTons = BigDecimal.ZERO.setScale(3);

	@Column(name = "tons_incomplete", nullable = false)
	boolean tonsIncomplete;

	@Column(name = "container_estimate", nullable = false, precision = 6, scale = 1)
	BigDecimal containerEstimate = BigDecimal.ZERO.setScale(1);

	@Column(name = "quote_total", nullable = false, precision = 16, scale = 2)
	BigDecimal quoteTotal = BigDecimal.ZERO.setScale(2);

	@Column(name = "won_total_tons", precision = 12, scale = 3)
	BigDecimal wonTotalTons;

	@Column(name = "won_tons_incomplete")
	Boolean wonTonsIncomplete;

	@Column(name = "won_total", precision = 16, scale = 2)
	BigDecimal wonTotal;

	@Enumerated(EnumType.STRING)
	@Column(name = "lost_reason", length = 30)
	LostReason lostReason;

	@Column(name = "lost_note", length = 500)
	String lostNote;

	@Enumerated(EnumType.STRING)
	@Column(name = "competitor_origin", length = 20)
	CompetitorOrigin competitorOrigin;

	@Column(name = "competitor_price", precision = 12, scale = 2)
	BigDecimal competitorPrice;

	/** Istanbul date of the transition into WON. */
	@Column(name = "won_at")
	LocalDate wonAt;

	/** Istanbul date the quote first became EXPIRED or LOST; never overwritten (EXPIRED then LOST counts once). */
	@Column(name = "missed_at")
	LocalDate missedAt;

	/** The quote this one was duplicated from (re-quote chain). */
	@Column(name = "source_quote_id")
	UUID sourceQuoteId;

	/** Informational link to the quote number of an earlier deal of the same customer (no status effect). */
	@Column(name = "related_quote_no", length = 20)
	String relatedQuoteNo;

	/** Istanbul date the customer's inquiry arrived (defaults to the creation day). */
	@Column(name = "inquiry_received_at", nullable = false)
	LocalDate inquiryReceivedAt;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	InquirySource source;

	@Column(name = "source_detail", length = 100)
	String sourceDetail;

	@Enumerated(EnumType.STRING)
	@Column(name = "not_quoted_reason", length = 30)
	NotQuotedReason notQuotedReason;

	@Column(name = "not_quoted_note", length = 500)
	String notQuotedNote;

	/** Order confirmation, set when the quote becomes WON (null before). The quote stays WON when the order is cancelled. */
	@Enumerated(EnumType.STRING)
	@Column(name = "order_status", length = 30)
	OrderStatus orderStatus;

	@Column(name = "pi_no", length = 50)
	String piNo;

	@Column(name = "pi_date")
	LocalDate piDate;

	@Column(name = "advance_received_at")
	LocalDate advanceReceivedAt;

	@Column(name = "lc_received_at")
	LocalDate lcReceivedAt;

	/** L/C latest shipment date and expiry (D32), planned loading date (D33), PI validity (D35). */
	@Column(name = "lc_latest_shipment_date")
	LocalDate lcLatestShipmentDate;

	@Column(name = "lc_expiry_date")
	LocalDate lcExpiryDate;

	@Column(name = "planned_loading_date")
	LocalDate plannedLoadingDate;

	@Column(name = "pi_valid_until")
	LocalDate piValidUntil;

	/** Day an auto-closed order was restored; restarts the auto-close clock. */
	@Column(name = "order_restored_at")
	LocalDate orderRestoredAt;

	@Column(name = "confirmed_at")
	LocalDate confirmedAt;

	@Column(name = "cancelled_at")
	LocalDate cancelledAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "cancel_reason", length = 30)
	CancelReason cancelReason;

	@Column(name = "cancel_note", length = 500)
	String cancelNote;

	/** True when the price list used at send time became valid after the quote was created. */
	@Column(name = "price_list_changed", nullable = false)
	boolean priceListChanged;

	/** The trade measure behind a loss with reason TRADE_MEASURE (optional). */
	@Column(name = "trade_measure_id")
	UUID tradeMeasureId;

	@Column(name = "order_reference", length = 50)
	String orderReference;

	@Column(columnDefinition = "text")
	String note;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	@OneToMany(mappedBy = "quote", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("lineNo ASC")
	List<QuoteLine> lines = new ArrayList<>();

	protected Quote() {
	}

	Quote(String quoteNo, UUID customerId, UUID ownerId, Instant now) {
		this.quoteNo = quoteNo;
		this.customerId = customerId;
		this.ownerId = ownerId;
		this.createdAt = now;
		this.updatedAt = now;
		this.inquiryReceivedAt = LocalDate.ofInstant(now, com.wiresales.common.BusinessClock.ZONE);
	}

	public UUID getId() {
		return id;
	}

	public UUID getOwnerId() {
		return ownerId;
	}

	public QuoteStatus getStatus() {
		return status;
	}

	void setIncoterm(Incoterm incoterm) {
		this.incoterm = incoterm;
		this.freightIncluded = incoterm != null && incoterm.freightIncluded();
	}

	/** Recomputes line values and the quote totals. Totals sent by a client are never used. */
	void recalculate(BigDecimal tonsPerContainer) {
		BigDecimal total = BigDecimal.ZERO.setScale(2);
		BigDecimal tons = BigDecimal.ZERO.setScale(3);
		boolean incomplete = false;
		for (QuoteLine line : lines) {
			line.recalculate();
			total = total.add(line.lineTotal);
			if (line.tonsUnknown) {
				incomplete = true;
			}
			else {
				tons = tons.add(line.estimatedTons);
			}
		}
		this.quoteTotal = total;
		this.totalTons = tons;
		this.tonsIncomplete = incomplete;
		this.containerEstimate = QuoteMath.containerEstimate(tons, tonsPerContainer);
	}

	/** Clears everything a WON or LOST outcome set; used by a manager reopen. */
	void clearOutcome() {
		wonTotalTons = null;
		wonTonsIncomplete = null;
		wonTotal = null;
		lostReason = null;
		lostNote = null;
		competitorOrigin = null;
		competitorPrice = null;
		tradeMeasureId = null;
		wonAt = null;
		missedAt = null;
		orderReference = null;
		clearOrder();
		for (QuoteLine line : lines) {
			line.clearOutcome();
		}
	}

	void clearOrder() {
		orderStatus = null;
		piNo = null;
		piDate = null;
		advanceReceivedAt = null;
		lcReceivedAt = null;
		lcLatestShipmentDate = null;
		lcExpiryDate = null;
		plannedLoadingDate = null;
		piValidUntil = null;
		orderRestoredAt = null;
		confirmedAt = null;
		cancelledAt = null;
		cancelReason = null;
		cancelNote = null;
	}

	void touch(Instant now) {
		this.updatedAt = now;
	}
}
