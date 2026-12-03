package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.Coating;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.Unit;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "quote_line")
public class QuoteLine {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "quote_id", nullable = false)
	Quote quote;

	@Column(name = "line_no", nullable = false)
	int lineNo;

	@Enumerated(EnumType.STRING)
	@Column(name = "product_category", nullable = false, length = 30)
	ProductCategory productCategory;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	Coating coating;

	@Column(name = "diameter_mm", precision = 5, scale = 2)
	BigDecimal diameterMm;

	@Column(name = "zinc_gsm")
	Integer zincGsm;

	@Column(length = 30)
	String aperture;

	@Column(name = "panel_or_roll_size", length = 50)
	String panelOrRollSize;

	@Column(length = 300)
	String specification;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10)
	Unit unit;

	@Column(nullable = false, precision = 14, scale = 3)
	BigDecimal quantity;

	@Column(name = "unit_price", nullable = false, precision = 14, scale = 2)
	BigDecimal unitPrice;

	@Column(name = "unit_weight_kg", precision = 10, scale = 3)
	BigDecimal unitWeightKg;

	@Column(name = "estimated_tons", precision = 12, scale = 3)
	BigDecimal estimatedTons;

	@Column(name = "tons_unknown", nullable = false)
	boolean tonsUnknown;

	@Column(name = "line_total", nullable = false, precision = 16, scale = 2)
	BigDecimal lineTotal;

	@Column(name = "won_quantity", precision = 14, scale = 3)
	BigDecimal wonQuantity;

	@Column(name = "won_tons", precision = 12, scale = 3)
	BigDecimal wonTons;

	@Column(name = "won_value", precision = 16, scale = 2)
	BigDecimal wonValue;

	/** Final agreed price per unit, recorded on ACCEPTED; wonValue uses it instead of unitPrice when set. */
	@Column(name = "final_unit_price", precision = 14, scale = 2)
	BigDecimal finalUnitPrice;

	/** Price per metric ton (null when the unit weight is unknown); kept in sync by {@link #recalculate}. */
	@Column(name = "price_per_ton", precision = 16, scale = 2)
	BigDecimal pricePerTon;

	@Column(name = "won_price_per_ton", precision = 16, scale = 2)
	BigDecimal wonPricePerTon;


	/** Optional 2-letter country where the steel was melted (EU anti-dumping rules look at it). */
	@Column(name = "melt_country", length = 2)
	String meltCountry;

	// Snapshot of the list check, written when the quote is sent (see QuotePriceChecker).
	@Column(name = "list_price_per_ton", precision = 16, scale = 2)
	BigDecimal listPricePerTon;

	@Column(name = "floor_price_per_ton", precision = 16, scale = 2)
	BigDecimal floorPricePerTon;

	@Column(name = "discount_pct", precision = 7, scale = 2)
	BigDecimal discountPct;

	@Column(name = "below_floor", nullable = false)
	boolean belowFloor;

	@Column(name = "list_check_skipped", length = 30)
	String listCheckSkipped;

	/** For a below-floor line: APPROVED (covered by an approval) or NOT_REQUIRED (sent by a manager). */
	@Column(name = "floor_approval", length = 20)
	String floorApproval;

	protected QuoteLine() {
	}

	QuoteLine(Quote quote, int lineNo) {
		this.quote = quote;
		this.lineNo = lineNo;
	}

	public UUID getId() {
		return id;
	}

	/** True if any structured spec field is filled (coating alone does not count, per spec). */
	boolean hasStructuredSpec() {
		return diameterMm != null || zincGsm != null || notBlank(aperture) || notBlank(panelOrRollSize);
	}

	boolean hasSpecification() {
		return notBlank(specification) || hasStructuredSpec();
	}

	/** Recomputes estimatedTons, tonsUnknown and lineTotal from quantity, price and unit weight. */
	void recalculate() {
		this.estimatedTons = QuoteMath.tons(unit, quantity, unitWeightKg);
		this.tonsUnknown = estimatedTons == null;
		this.lineTotal = QuoteMath.value(quantity, unitPrice);
		this.pricePerTon = QuoteMath.pricePerTon(unit, unitPrice, unitWeightKg);
	}

	/** Records the won part of a line (partial win). Zero quantity is known to be 0 tons even without a unit weight. */
	void recordWin(BigDecimal wonQty) {
		this.wonQuantity = wonQty;
		this.wonTons = wonQty.signum() == 0 ? BigDecimal.ZERO.setScale(3) : QuoteMath.tons(unit, wonQty, unitWeightKg);
		BigDecimal wonUnitPrice = finalUnitPrice != null ? finalUnitPrice : unitPrice;
		this.wonValue = QuoteMath.value(wonQty, wonUnitPrice);
		this.wonPricePerTon = wonQty.signum() == 0 ? null : QuoteMath.pricePerTon(unit, wonUnitPrice, unitWeightKg);
	}

	void clearOutcome() {
		wonQuantity = null;
		wonTons = null;
		wonValue = null;
		wonPricePerTon = null;
		finalUnitPrice = null;
	}

	private static boolean notBlank(String s) {
		return s != null && !s.isBlank();
	}
}
