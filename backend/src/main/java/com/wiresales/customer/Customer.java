package com.wiresales.customer;

import com.wiresales.quote.QuoteEnums.InquirySource;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer")
public class Customer {

	public enum Segment {
		DISTRIBUTOR, FENCE_INSTALLER, CONTRACTOR_PROJECT, AGRICULTURE, MANUFACTURER, RETAIL, OTHER
	}

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(name = "normalized_name", nullable = false, length = 200)
	private String normalizedName;

	@Column(name = "country_code", nullable = false, length = 2)
	private String countryCode;

	@Column(name = "contact_name", length = 120)
	private String contactName;

	@Column(name = "contact_email", length = 200)
	private String contactEmail;

	@Column(name = "contact_phone", length = 40)
	private String contactPhone;

	/** The owning rep: the creator on quick-create; changed only by a manager (reassign) or user deactivation. */
	@Column(name = "owner_id", nullable = false)
	private UUID ownerId;

	/** First source of the customer (copied from the lead on conversion); not edited later. */
	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private InquirySource source;

	@Column(name = "source_detail", length = 100)
	private String sourceDetail;

	@Enumerated(EnumType.STRING)
	@Column(length = 30)
	private Segment segment;

	@Column(name = "group_name", length = 120)
	private String groupName;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	/** The last editor; null until the first edit. */
	@Column(name = "updated_by")
	private UUID updatedBy;

	@Version
	private int version;

	protected Customer() {
	}

	public Customer(String name, String normalizedName, String countryCode, String contactName, String contactEmail,
			String contactPhone, UUID ownerId, Instant now) {
		this.name = name;
		this.normalizedName = normalizedName;
		this.countryCode = countryCode;
		this.contactName = contactName;
		this.contactEmail = contactEmail;
		this.contactPhone = contactPhone;
		this.ownerId = ownerId;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void setSource(InquirySource source, String sourceDetail) {
		this.source = source;
		this.sourceDetail = sourceDetail;
	}

	public Segment getSegment() {
		return segment;
	}

	public String getGroupName() {
		return groupName;
	}

	public void setSegmentAndGroup(Segment segment, String groupName) {
		this.segment = segment;
		this.groupName = groupName;
	}

	public InquirySource getSource() {
		return source;
	}

	public String getSourceDetail() {
		return sourceDetail;
	}

	/** Applies an edit; the caller has already validated and normalized every value. */
	void applyEdit(String name, String normalizedName, String countryCode, String contactName, String contactEmail,
			String contactPhone, UUID editor, Instant now) {
		this.name = name;
		this.normalizedName = normalizedName;
		this.countryCode = countryCode;
		this.contactName = contactName;
		this.contactEmail = contactEmail;
		this.contactPhone = contactPhone;
		this.updatedBy = editor;
		this.updatedAt = now;
	}

	/** Moves the customer to another owner (manager action or user deactivation). */
	public void reassignTo(UUID newOwnerId, UUID actor, Instant now) {
		this.ownerId = newOwnerId;
		this.updatedBy = actor;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getNormalizedName() {
		return normalizedName;
	}

	public String getCountryCode() {
		return countryCode;
	}

	public String getContactName() {
		return contactName;
	}

	public String getContactEmail() {
		return contactEmail;
	}

	public String getContactPhone() {
		return contactPhone;
	}

	public UUID getOwnerId() {
		return ownerId;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public UUID getUpdatedBy() {
		return updatedBy;
	}

	public int getVersion() {
		return version;
	}
}
