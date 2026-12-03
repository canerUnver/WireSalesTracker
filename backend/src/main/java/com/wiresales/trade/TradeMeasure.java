package com.wiresales.trade;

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
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * A trade measure (anti-dumping duty, quota, ...) that affects some countries and product categories. Countries are
 * 2-letter codes or the token {@code EU}, which stands for the EU-27 (see {@link EuMembers}); an empty category list
 * means every category. Lists are stored comma-separated.
 */
@Entity
@Table(name = "trade_measure")
public class TradeMeasure {

	public enum Type {
		ANTI_DUMPING, QUOTA, SAFEGUARD, CBAM, SANCTIONS, OTHER
	}

	public enum Status {
		INVESTIGATION, REGISTRATION, PROVISIONAL, DEFINITIVE, EXPIRED
	}

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(nullable = false, length = 200)
	String name;

	@Enumerated(EnumType.STRING)
	@Column(name = "measure_type", nullable = false, length = 20)
	Type type;

	@Column(name = "scope_countries", nullable = false, length = 500)
	String scopeCountries;

	@Column(name = "product_categories", length = 500)
	String productCategories;

	@Column(name = "cn_codes", length = 500)
	String cnCodes;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	Status status;

	@Column(name = "expected_date")
	LocalDate expectedDate;

	@Column(name = "duty_rate", length = 200)
	String dutyRate;

	@Column(name = "source_url", length = 500)
	String sourceUrl;

	@Column(length = 1000)
	String note;

	@Column(nullable = false)
	boolean active = true;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected TradeMeasure() {
	}

	TradeMeasure(Instant now) {
		this.createdAt = now;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public Type getType() {
		return type;
	}

	public Status getStatus() {
		return status;
	}

	public boolean isActive() {
		return active;
	}

	/** The scope as stored (may contain the token EU). */
	public List<String> scopeList() {
		return split(scopeCountries);
	}

	public List<ProductCategory> categoryList() {
		return split(productCategories).stream().map(ProductCategory::valueOf).toList();
	}

	static String join(List<String> values) {
		return values == null || values.isEmpty() ? null : String.join(",", values);
	}

	private static List<String> split(String csv) {
		if (csv == null || csv.isBlank()) {
			return List.of();
		}
		return Arrays.stream(csv.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
	}
}
