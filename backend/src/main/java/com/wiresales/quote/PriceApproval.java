package com.wiresales.quote;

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
import java.util.UUID;

/** A rep's request to quote below the floor price. The below-floor lines are in {@link PriceApprovalLine}. */
@Entity
@Table(name = "price_approval")
public class PriceApproval {

	public enum Status {
		PENDING, APPROVED, REJECTED
	}

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	@Column(name = "quote_id", nullable = false)
	UUID quoteId;

	@Column(name = "requested_by", nullable = false)
	UUID requestedBy;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	Status status = Status.PENDING;

	@Column(nullable = false, length = 500)
	String reason;

	@Column(name = "competitor_info", length = 500)
	String competitorInfo;

	@Column(name = "decided_by")
	UUID decidedBy;

	@Column(name = "decided_at")
	Instant decidedAt;

	@Column(name = "decision_note", length = 500)
	String decisionNote;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	Instant updatedAt;

	@Version
	int version;

	protected PriceApproval() {
	}

	PriceApproval(UUID quoteId, UUID requestedBy, String reason, String competitorInfo, Instant now) {
		this.quoteId = quoteId;
		this.requestedBy = requestedBy;
		this.reason = reason;
		this.competitorInfo = competitorInfo;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}
}
