package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.ActivityType;
import com.wiresales.quote.QuoteEnums.FollowUpChannel;
import com.wiresales.quote.QuoteEnums.FollowUpOutcome;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Append-only history of a quote. {@code userId} is null for the SYSTEM actor (scheduled jobs). */
@Entity
@Table(name = "quote_activity")
public class QuoteActivity {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	UUID id;

	/** Database-generated insertion order; read only, used for sorting. */
	@Column(insertable = false, updatable = false)
	Long seq;

	@Column(name = "quote_id", nullable = false)
	UUID quoteId;

	@Column(name = "user_id")
	UUID userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	ActivityType type;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	FollowUpChannel channel;

	@Enumerated(EnumType.STRING)
	@Column(length = 30)
	FollowUpOutcome outcome;

	@Enumerated(EnumType.STRING)
	@Column(name = "from_status", length = 20)
	QuoteStatus fromStatus;

	@Enumerated(EnumType.STRING)
	@Column(name = "to_status", length = 20)
	QuoteStatus toStatus;

	@Column(length = 1000)
	String note;

	@Column(name = "created_at", nullable = false)
	Instant createdAt;

	/** Day the contact happened (FOLLOW_UP only; may be back-dated within the window). */
	@Column(name = "contacted_on")
	LocalDate contactedOn;

	/** RESCHEDULE only: the follow-up date before and after the move. */
	@Column(name = "from_date")
	LocalDate fromDate;

	@Column(name = "to_date")
	LocalDate toDate;

	protected QuoteActivity() {
	}

	private QuoteActivity(UUID quoteId, UUID userId, ActivityType type, Instant now) {
		this.quoteId = quoteId;
		this.userId = userId;
		this.type = type;
		this.createdAt = now;
	}

	public UUID getId() {
		return id;
	}

	static QuoteActivity statusChange(UUID quoteId, UUID userId, QuoteStatus from, QuoteStatus to, String note,
			Instant now) {
		QuoteActivity a = new QuoteActivity(quoteId, userId, ActivityType.STATUS_CHANGE, now);
		a.fromStatus = from;
		a.toStatus = to;
		a.note = note;
		return a;
	}

	static QuoteActivity followUp(UUID quoteId, UUID userId, FollowUpChannel channel, FollowUpOutcome outcome,
			String note, LocalDate contactedOn, Instant now) {
		QuoteActivity a = new QuoteActivity(quoteId, userId, ActivityType.FOLLOW_UP, now);
		a.channel = channel;
		a.outcome = outcome;
		a.note = note;
		a.contactedOn = contactedOn;
		return a;
	}

	static QuoteActivity reschedule(UUID quoteId, UUID userId, LocalDate from, LocalDate to, String note, Instant now) {
		QuoteActivity a = new QuoteActivity(quoteId, userId, ActivityType.RESCHEDULE, now);
		a.fromDate = from;
		a.toDate = to;
		a.note = note;
		return a;
	}

	static QuoteActivity reassign(UUID quoteId, UUID actorId, String note, Instant now) {
		QuoteActivity a = new QuoteActivity(quoteId, actorId, ActivityType.REASSIGN, now);
		a.note = note;
		return a;
	}

	static QuoteActivity revision(UUID quoteId, UUID actorId, String note, Instant now) {
		QuoteActivity a = new QuoteActivity(quoteId, actorId, ActivityType.REVISION, now);
		a.note = note;
		return a;
	}

	static QuoteActivity system(UUID quoteId, UUID userId, String note, Instant now) {
		QuoteActivity a = new QuoteActivity(quoteId, userId, ActivityType.SYSTEM, now);
		a.note = note;
		return a;
	}
}
