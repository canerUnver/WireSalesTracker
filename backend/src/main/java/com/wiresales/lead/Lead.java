package com.wiresales.lead;

import com.wiresales.quote.QuoteEnums.InquirySource;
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
import java.util.UUID;

/** A prospect met at a fair, on the web or by cold outreach, before it becomes a customer. State changes via the service. */
@Entity
@Table(name = "lead")
public class Lead {

	public enum LeadStatus {
		OPEN, CONVERTED, DISCARDED
	}

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "company_name", nullable = false, length = 200)
	String companyName;

	@Column(name = "country_code", length = 2)
	String countryCode;

	@Column(name = "contact_name", length = 120)
	String contactName;

	@Column(name = "contact_email", length = 200)
	String contactEmail;

	@Column(name = "contact_phone", length = 40)
	String contactPhone;

	@Column(name = "product_interest", length = 500)
	String productInterest;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	InquirySource source;

	@Column(name = "source_detail", length = 100)
	String sourceDetail;

	@Column(length = 1000)
	String note;

	@Column(name = "owner_id", nullable = false)
	UUID ownerId;

	@Column(name = "next_follow_up_date")
	LocalDate nextFollowUpDate;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	LeadStatus status = LeadStatus.OPEN;

	@Column(name = "converted_customer_id")
	UUID convertedCustomerId;

	@Column(name = "converted_at")
	LocalDate convertedAt;

	@Column(name = "discard_reason", length = 300)
	String discardReason;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected Lead() {
	}

	Lead(String companyName, UUID ownerId, Instant now) {
		this.companyName = companyName;
		this.ownerId = ownerId;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public UUID getOwnerId() {
		return ownerId;
	}

	public LeadStatus getStatus() {
		return status;
	}
}
