package com.wiresales.lead;

import com.wiresales.customer.CustomerDtos.CustomerResponse;
import com.wiresales.lead.Lead.LeadStatus;
import com.wiresales.quote.QuoteEnums.InquirySource;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class LeadDtos {

	private LeadDtos() {
	}

	/** {@code ownerId} from a client is ignored: the owner is the caller. */
	public record CreateLeadRequest(
			@NotBlank @Size(max = 200) String companyName,
			@Size(max = 2) String countryCode,
			@Size(max = 120) String contactName,
			@Size(max = 200) String contactEmail,
			@Size(max = 40) String contactPhone,
			@Size(max = 500) String productInterest,
			InquirySource source,
			@Size(max = 100) String sourceDetail,
			@Size(max = 1000) String note,
			LocalDate nextFollowUpDate) {
	}

	/** Partial update of an OPEN lead: null = unchanged, a blank string clears an optional text field. */
	public record UpdateLeadRequest(
			@Size(max = 200) String companyName,
			@Size(max = 2) String countryCode,
			@Size(max = 120) String contactName,
			@Size(max = 200) String contactEmail,
			@Size(max = 40) String contactPhone,
			@Size(max = 500) String productInterest,
			InquirySource source,
			@Size(max = 100) String sourceDetail,
			@Size(max = 1000) String note,
			LocalDate nextFollowUpDate,
			Integer version) {
	}

	public record DiscardLeadRequest(@NotBlank @Size(max = 300) String reason) {
	}

	public record ReassignLeadRequest(@NotNull UUID ownerId) {
	}

	/** {@code overdue}: an OPEN lead whose follow-up date is before today. */
	public record LeadResponse(UUID id, String companyName, String countryCode, String contactName, String contactEmail,
			String contactPhone, String productInterest, InquirySource source, String sourceDetail, String note,
			UUID ownerId, String ownerName, LocalDate nextFollowUpDate, boolean overdue, LeadStatus status,
			UUID convertedCustomerId, LocalDate convertedAt, String discardReason, Instant createdAt, Instant updatedAt,
			int version) {
	}

	public record LeadPage(List<LeadResponse> items, int page, int size, long totalItems) {
	}

	public record ConvertLeadResponse(LeadResponse lead, CustomerResponse customer) {
	}
}
