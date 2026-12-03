package com.wiresales.target;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/** The target of one rep for one month (month = first day). */
@Entity
@Table(name = "sales_target")
public class SalesTarget {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "rep_id", nullable = false)
	UUID repId;

	@Column(nullable = false)
	LocalDate month;

	@Column(nullable = false, precision = 12, scale = 3)
	BigDecimal tons;

	@Column(name = "value_usd", precision = 16, scale = 2)
	BigDecimal valueUsd;

	@Column(name = "value_eur", precision = 16, scale = 2)
	BigDecimal valueEur;

	@Column(name = "value_try", precision = 16, scale = 2)
	BigDecimal valueTry;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected SalesTarget() {
	}

	SalesTarget(UUID repId, LocalDate month, Instant now) {
		this.repId = repId;
		this.month = month;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public UUID getRepId() {
		return repId;
	}

	public LocalDate getMonth() {
		return month;
	}

	public BigDecimal getTons() {
		return tons;
	}

	public BigDecimal getValueUsd() {
		return valueUsd;
	}

	public BigDecimal getValueEur() {
		return valueEur;
	}

	public BigDecimal getValueTry() {
		return valueTry;
	}

	public int getVersion() {
		return version;
	}
}
