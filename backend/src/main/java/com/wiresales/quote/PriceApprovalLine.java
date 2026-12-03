package com.wiresales.quote;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** One below-floor line at request time. {@code pricePerTon} is the lowest price the approval allows. */
@Entity
@Table(name = "price_approval_line")
public class PriceApprovalLine {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "approval_id", nullable = false)
	UUID approvalId;

	@Column(name = "line_no", nullable = false)
	int lineNo;

	@Column(name = "price_per_ton", nullable = false, precision = 16, scale = 2)
	BigDecimal pricePerTon;

	@Column(name = "list_price_per_ton", nullable = false, precision = 16, scale = 2)
	BigDecimal listPricePerTon;

	@Column(name = "floor_price_per_ton", nullable = false, precision = 16, scale = 2)
	BigDecimal floorPricePerTon;

	@Column(name = "discount_pct", nullable = false, precision = 7, scale = 2)
	BigDecimal discountPct;

	protected PriceApprovalLine() {
	}

	PriceApprovalLine(UUID approvalId, int lineNo, BigDecimal pricePerTon, BigDecimal listPricePerTon,
			BigDecimal floorPricePerTon, BigDecimal discountPct) {
		this.approvalId = approvalId;
		this.lineNo = lineNo;
		this.pricePerTon = pricePerTon;
		this.listPricePerTon = listPricePerTon;
		this.floorPricePerTon = floorPricePerTon;
		this.discountPct = discountPct;
	}
}
