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

/** A customer's target price for one line, recorded with a COUNTER_OFFER follow-up (line unit and quote currency). */
@Entity
@Table(name = "quote_activity_line_price")
public class QuoteActivityLinePrice {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "activity_id", nullable = false)
	UUID activityId;

	@Column(name = "quote_line_id", nullable = false)
	UUID quoteLineId;

	@Column(name = "target_price", nullable = false, precision = 14, scale = 2)
	BigDecimal targetPrice;

	protected QuoteActivityLinePrice() {
	}

	QuoteActivityLinePrice(UUID activityId, UUID quoteLineId, BigDecimal targetPrice) {
		this.activityId = activityId;
		this.quoteLineId = quoteLineId;
		this.targetPrice = targetPrice;
	}
}
