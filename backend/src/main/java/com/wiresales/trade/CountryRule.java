package com.wiresales.trade;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** Per-country export notes: the documents the buyer's country requires (one per line) and free notes. */
@Entity
@Table(name = "country_rule")
public class CountryRule {

	@Id
	@Column(name = "country_code", length = 2)
	String countryCode;

	@Column(name = "required_documents", columnDefinition = "text")
	String requiredDocuments;

	@Column(columnDefinition = "text")
	String notes;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Column(name = "updated_by")
	UUID updatedBy;

	@Version
	int version;

	protected CountryRule() {
	}

	CountryRule(String countryCode) {
		this.countryCode = countryCode;
	}
}
