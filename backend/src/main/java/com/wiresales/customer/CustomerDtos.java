package com.wiresales.customer;

import com.wiresales.customer.Customer.Segment;
import com.wiresales.quote.QuoteEnums.InquirySource;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class CustomerDtos {

	private CustomerDtos() {
	}

	/** Quick-create needs only name and country; contact fields are optional. {@code ownerId} from a client is ignored. */
	public record CreateCustomerRequest(
			@NotBlank @Size(max = 200) String name,
			@NotBlank @Size(min = 2, max = 2, message = "İki harfli ülke kodu olmalıdır.") String countryCode,
			@Size(max = 120) String contactName,
			@Size(max = 200) String contactEmail,
			@Size(max = 40) String contactPhone,
			InquirySource source,
			@Size(max = 100) String sourceDetail,
			Segment segment,
			@Size(max = 120) String groupName) {
	}

	/**
	 * Partial update: a null (or missing) field is left unchanged; a blank contact field or group name clears the value.
	 * Unknown fields (ownerId, normalizedName, createdAt, ...) are ignored. {@code version} is optional; if sent and
	 * stale the request returns 409 CONFLICT. Assumption: a segment cannot be cleared once set (null = unchanged).
	 */
	public record UpdateCustomerRequest(
			@Size(max = 200) String name,
			@Size(max = 2) String countryCode,
			@Size(max = 120) String contactName,
			@Size(max = 200) String contactEmail,
			@Size(max = 40) String contactPhone,
			Integer version,
			Segment segment,
			@Size(max = 120) String groupName) {
	}

	/** Full replacement of a contact (PUT); role defaults to OTHER. */
	public record ContactRequest(
			@NotBlank @Size(max = 120) String name,
			CustomerContact.Role role,
			@Size(max = 200) String email,
			@Size(max = 40) String phone,
			Boolean whatsApp,
			@Size(max = 10) String language,
			Boolean primary,
			Integer version) {
	}

	public record ContactResponse(UUID id, UUID customerId, String name, CustomerContact.Role role, String email,
			String phone, boolean whatsApp, String language, boolean primary, int version) {

		static ContactResponse from(CustomerContact c) {
			return new ContactResponse(c.id, c.customerId, c.name, c.role, c.email, c.phone, c.whatsapp, c.language,
					c.primary, c.version);
		}
	}

	/** Manager-only: the new owning rep. */
	public record ReassignCustomerRequest(@NotNull UUID ownerId) {
	}

	/** The reassigned customer and how many open quotes moved with it. */
	public record ReassignCustomerResponse(CustomerResponse customer, int movedQuoteCount) {
	}

	/**
	 * The last four fields are filled on the list (GET /api/customers) only and are null on a single customer:
	 * {@code openQuoteCount} (DRAFT, SENT, NEGOTIATING), {@code lastQuoteAt} (latest sentAt of a non-superseded quote),
	 * {@code lastWonAt}, {@code wonTons12m} (tons won in the last 12 months, string) and its "at least" flag
	 * {@code wonTons12mIncomplete}.
	 */
	public record CustomerResponse(UUID id, String name, String countryCode, String contactName, String contactEmail,
			String contactPhone, UUID ownerId, Instant createdAt, Instant updatedAt, UUID updatedBy, int version, InquirySource source,
			String sourceDetail, Segment segment, String groupName, String ownerName, Integer openQuoteCount,
			LocalDate lastQuoteAt, LocalDate lastWonAt, String wonTons12m, Boolean wonTons12mIncomplete) {

		static CustomerResponse from(Customer c, String ownerName) {
			return new CustomerResponse(c.getId(), c.getName(), c.getCountryCode(), c.getContactName(),
					c.getContactEmail(), c.getContactPhone(), c.getOwnerId(), c.getCreatedAt(), c.getUpdatedAt(),
					c.getUpdatedBy(), c.getVersion(), c.getSource(), c.getSourceDetail(), c.getSegment(),
					c.getGroupName(), ownerName, null, null, null, null, null);
		}

		/** List item: stats is null for a customer without any quote (count 0, no dates, 0 tons). */
		static CustomerResponse from(Customer c, String ownerName, CustomerNamePaging.Stats stats) {
			CustomerResponse base = from(c, ownerName);
			return new CustomerResponse(base.id, base.name, base.countryCode, base.contactName, base.contactEmail,
					base.contactPhone, base.ownerId, base.createdAt, base.updatedAt, base.updatedBy, base.version,
					base.source, base.sourceDetail, base.segment, base.groupName, base.ownerName,
					stats == null ? 0 : stats.openQuoteCount(), stats == null ? null : stats.lastQuoteAt(),
					stats == null ? null : stats.lastWonAt(),
					(stats == null ? java.math.BigDecimal.ZERO : stats.wonTons12m()).setScale(3).toPlainString(),
					stats != null && stats.wonTons12mIncomplete());
		}
	}
}
