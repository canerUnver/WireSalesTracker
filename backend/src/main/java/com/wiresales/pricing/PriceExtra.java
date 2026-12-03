package com.wiresales.pricing;

import com.wiresales.quote.QuoteEnums.Coating;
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

/**
 * An amount per ton added to the base price when a line matches every filled condition. Empty conditions match
 * everything; a condition on a value the line lacks (a diameter range on a line without diameter) does not match.
 */
@Entity
@Table(name = "price_extra")
public class PriceExtra {

	public enum Type {
		DIAMETER, COATING, ZINC_CLASS, PACKING, SMALL_LOT, OTHER
	}

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Enumerated(EnumType.STRING)
	@Column(name = "product_category", length = 30)
	ProductCategory productCategory;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 3)
	Currency currency;

	@Enumerated(EnumType.STRING)
	@Column(name = "extra_type", nullable = false, length = 20)
	Type type;

	@Column(name = "diameter_min_mm", precision = 5, scale = 2)
	BigDecimal diameterMinMm;

	@Column(name = "diameter_max_mm", precision = 5, scale = 2)
	BigDecimal diameterMaxMm;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	Coating coating;

	@Column(name = "zinc_gsm_min")
	Integer zincGsmMin;

	@Column(name = "zinc_gsm_max")
	Integer zincGsmMax;

	@Column(name = "max_tons", precision = 12, scale = 3)
	BigDecimal maxTons;

	@Column(name = "amount_per_ton", nullable = false, precision = 14, scale = 2)
	BigDecimal amountPerTon;

	@Column(name = "valid_from", nullable = false)
	LocalDate validFrom;

	@Column(nullable = false)
	boolean active = true;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected PriceExtra() {
	}

	PriceExtra(Instant now) {
		this.createdAt = now;
		this.updatedAt = now;
	}
}
