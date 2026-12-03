package com.wiresales.pricing;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Base price per metric ton of a category and currency from {@code validFrom}; older rows are the price history. */
@Entity
@Table(name = "price_base")
public class PriceBase {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Enumerated(EnumType.STRING)
	@Column(name = "product_category", nullable = false, length = 30)
	ProductCategory productCategory;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 3)
	Currency currency;

	@Column(name = "base_price_per_ton", nullable = false, precision = 14, scale = 2)
	BigDecimal basePricePerTon;

	@Column(name = "valid_from", nullable = false)
	LocalDate validFrom;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected PriceBase() {
	}

	PriceBase(Instant now) {
		this.createdAt = now;
		this.updatedAt = now;
	}
}
