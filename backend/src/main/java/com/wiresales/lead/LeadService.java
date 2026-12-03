package com.wiresales.lead;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.CustomerDtos.CreateCustomerRequest;
import com.wiresales.customer.CustomerDtos.CustomerResponse;
import com.wiresales.customer.CustomerService;
import com.wiresales.lead.Lead.LeadStatus;
import com.wiresales.lead.LeadDtos.ConvertLeadResponse;
import com.wiresales.lead.LeadDtos.CreateLeadRequest;
import com.wiresales.lead.LeadDtos.LeadPage;
import com.wiresales.lead.LeadDtos.LeadResponse;
import com.wiresales.lead.LeadDtos.UpdateLeadRequest;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leads: prospects before they are customers. A rep sees and edits only their own leads (another rep's lead is 404),
 * a manager sees all. Convert, discard and edit apply to OPEN leads only (409 LEAD_NOT_OPEN).
 */
@Service
public class LeadService {

	private static final Set<String> ISO_COUNTRIES = new HashSet<>(Arrays.asList(Locale.getISOCountries()));
	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

	private final LeadRepository leads;
	private final CustomerService customers;
	private final UserRepository users;
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public LeadService(LeadRepository leads, CustomerService customers, UserRepository users, OwnershipGuard guard,
			CurrentUserProvider currentUser, BusinessClock clock) {
		this.leads = leads;
		this.customers = customers;
		this.users = users;
		this.guard = guard;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	@Transactional
	public LeadResponse create(CreateLeadRequest r) {
		String company = blankToNull(r.companyName());
		if (company == null) {
			throw ApiException.validation("companyName", "Firma adı zorunludur.");
		}
		Lead lead = new Lead(company, guard.ownerForNewRecord(), clock.now());
		lead.countryCode = country(r.countryCode());
		lead.contactName = blankToNull(r.contactName());
		lead.contactEmail = email(r.contactEmail());
		lead.contactPhone = blankToNull(r.contactPhone());
		lead.productInterest = blankToNull(r.productInterest());
		lead.source = r.source();
		lead.sourceDetail = blankToNull(r.sourceDetail());
		lead.note = blankToNull(r.note());
		lead.nextFollowUpDate = followUp(r.nextFollowUpDate());
		return response(leads.saveAndFlush(lead));
	}

	/** A rep lists own leads; a manager all (optionally one rep). Overdue = OPEN with a follow-up date before today. */
	@Transactional(readOnly = true)
	public LeadPage list(LeadStatus status, boolean overdue, UUID ownerId, int page, int size) {
		if (ownerId != null && !currentUser.get().isManager() && !ownerId.equals(currentUser.id())) {
			throw ApiException.forbidden();
		}
		LocalDate today = clock.today();
		Specification<Lead> spec = guard.<Lead>visibleTo("ownerId");
		if (ownerId != null) {
			spec = spec.and((root, query, cb) -> cb.equal(root.get("ownerId"), ownerId));
		}
		if (status != null) {
			spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
		}
		if (overdue) {
			spec = spec.and((root, query, cb) -> cb.and(cb.equal(root.get("status"), LeadStatus.OPEN),
					cb.lessThan(root.<LocalDate>get("nextFollowUpDate"), today)));
		}
		Page<Lead> result = leads.findAll(spec, PageRequest.of(page, size,
				Sort.by(Sort.Order.asc("nextFollowUpDate").nullsLast(), Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
		return new LeadPage(responses(result.getContent()), page, size, result.getTotalElements());
	}

	@Transactional(readOnly = true)
	public LeadResponse get(UUID id) {
		return response(visible(id));
	}

	@Transactional
	public LeadResponse update(UUID id, UpdateLeadRequest r) {
		Lead lead = visible(id);
		requireOpen(lead);
		if (r.version() != null && r.version() != lead.version) {
			throw ApiException.conflict("CONFLICT", "Aday müşteri başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
		}
		if (r.companyName() != null) {
			String company = blankToNull(r.companyName());
			if (company == null) {
				throw ApiException.validation("companyName", "Firma adı zorunludur.");
			}
			lead.companyName = company;
		}
		if (r.countryCode() != null) {
			lead.countryCode = country(r.countryCode());
		}
		if (r.contactName() != null) {
			lead.contactName = blankToNull(r.contactName());
		}
		if (r.contactEmail() != null) {
			lead.contactEmail = email(r.contactEmail());
		}
		if (r.contactPhone() != null) {
			lead.contactPhone = blankToNull(r.contactPhone());
		}
		if (r.productInterest() != null) {
			lead.productInterest = blankToNull(r.productInterest());
		}
		if (r.source() != null) {
			lead.source = r.source();
		}
		if (r.sourceDetail() != null) {
			lead.sourceDetail = blankToNull(r.sourceDetail());
		}
		if (r.note() != null) {
			lead.note = blankToNull(r.note());
		}
		if (r.nextFollowUpDate() != null) {
			lead.nextFollowUpDate = followUp(r.nextFollowUpDate());
		}
		lead.updatedAt = clock.now();
		return response(leads.saveAndFlush(lead));
	}

	/**
	 * Creates the customer from the lead with the usual duplicate rule (409 DUPLICATE_CUSTOMER leaves the lead OPEN)
	 * and marks the lead CONVERTED. The customer belongs to the lead's owner (also when a manager converts) and takes
	 * the lead's source. A country is required (400).
	 */
	@Transactional
	public ConvertLeadResponse convert(UUID id) {
		Lead lead = visible(id);
		requireOpen(lead);
		if (lead.countryCode == null) {
			throw ApiException.validation("countryCode", "Adayı müşteriye dönüştürmek için ülke seçilmelidir.");
		}
		CustomerResponse customer = customers.create(new CreateCustomerRequest(lead.companyName, lead.countryCode,
				lead.contactName, lead.contactEmail, lead.contactPhone, lead.source, lead.sourceDetail, null, null), lead.ownerId);
		Instant now = clock.now();
		lead.status = LeadStatus.CONVERTED;
		lead.convertedCustomerId = customer.id();
		lead.convertedAt = clock.today();
		lead.nextFollowUpDate = null;
		lead.updatedAt = now;
		return new ConvertLeadResponse(response(leads.saveAndFlush(lead)), customer);
	}

	@Transactional
	public LeadResponse discard(UUID id, String reason) {
		Lead lead = visible(id);
		requireOpen(lead);
		String text = blankToNull(reason);
		if (text == null) {
			throw ApiException.validation("reason", "Neden zorunludur.");
		}
		lead.status = LeadStatus.DISCARDED;
		lead.discardReason = text;
		lead.nextFollowUpDate = null;
		lead.updatedAt = clock.now();
		return response(leads.saveAndFlush(lead));
	}

	/** Manager only (403 for a rep). The new owner must be an active user other than the current owner. */
	@Transactional
	public LeadResponse reassign(UUID id, UUID newOwnerId) {
		guard.requireCanChangeOwner();
		Lead lead = leads.findById(id).orElseThrow(ApiException::notFound);
		requireOpen(lead);
		AppUser target = users.findById(newOwnerId).filter(AppUser::isActive)
				.orElseThrow(() -> invalidTarget("Yeni sahip aktif bir kullanıcı olmalıdır."));
		if (target.getId().equals(lead.ownerId)) {
			throw invalidTarget("Aday müşteri zaten bu kullanıcıya ait.");
		}
		lead.ownerId = target.getId();
		lead.updatedAt = clock.now();
		return response(leads.saveAndFlush(lead));
	}

	// ------------------------------------------------------------------ helpers

	private Lead visible(UUID id) {
		Specification<Lead> byId = (root, query, cb) -> cb.equal(root.get("id"), id);
		return leads.findOne(guard.<Lead>visibleTo("ownerId").and(byId)).orElseThrow(guard::notFound);
	}

	private static void requireOpen(Lead lead) {
		if (lead.status != LeadStatus.OPEN) {
			throw ApiException.conflict("LEAD_NOT_OPEN", "Aday müşteri artık açık değil (" + lead.status + ").");
		}
	}

	private static ApiException invalidTarget(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REASSIGN_TARGET", message);
	}

	private LocalDate followUp(LocalDate date) {
		if (date != null && date.isBefore(clock.today())) {
			throw ApiException.validation("nextFollowUpDate", "Geçmiş bir tarih olamaz.");
		}
		if (date != null && date.isAfter(clock.today().plusDays(365))) {
			throw ApiException.validation("nextFollowUpDate", "En fazla 1 yıl sonrası olabilir.");
		}
		return date;
	}

	private static String country(String code) {
		String c = blankToNull(code);
		if (c == null) {
			return null;
		}
		c = c.toUpperCase(Locale.ROOT);
		if (!ISO_COUNTRIES.contains(c)) {
			throw ApiException.validation("countryCode", "İki harfli ülke kodu olmalıdır (örn. TR veya DE).");
		}
		return c;
	}

	private static String email(String value) {
		String e = blankToNull(value);
		if (e != null && !EMAIL.matcher(e).matches()) {
			throw ApiException.validation("contactEmail", "Geçerli bir e-posta adresi girin.");
		}
		return e;
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}

	private LeadResponse response(Lead lead) {
		return responses(List.of(lead)).get(0);
	}

	private List<LeadResponse> responses(Collection<Lead> list) {
		Map<UUID, String> names = users.findAllById(list.stream().map(l -> l.ownerId).collect(Collectors.toSet())).stream()
				.collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
		LocalDate today = clock.today();
		return list.stream().map(l -> new LeadResponse(l.id, l.companyName, l.countryCode, l.contactName, l.contactEmail,
				l.contactPhone, l.productInterest, l.source, l.sourceDetail, l.note, l.ownerId, names.get(l.ownerId),
				l.nextFollowUpDate, l.status == LeadStatus.OPEN && l.nextFollowUpDate != null
						&& l.nextFollowUpDate.isBefore(today),
				l.status, l.convertedCustomerId, l.convertedAt, l.discardReason, l.createdAt, l.updatedAt, l.version))
				.toList();
	}
}
