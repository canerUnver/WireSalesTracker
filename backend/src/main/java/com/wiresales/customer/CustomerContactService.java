package com.wiresales.customer;

import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.CustomerContact.Role;
import com.wiresales.customer.CustomerDtos.ContactRequest;
import com.wiresales.customer.CustomerDtos.ContactResponse;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Contact persons of a customer, with the customer edit rules: the owner or a manager (another rep's customer is 404).
 * Assumption: at most one primary contact; marking one primary clears the flag on the others. The first contact of a
 * customer becomes primary automatically.
 */
@Service
public class CustomerContactService {

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

	private final CustomerContactRepository contacts;
	private final CustomerService customers;
	private final BusinessClock clock;

	public CustomerContactService(CustomerContactRepository contacts, CustomerService customers, BusinessClock clock) {
		this.contacts = contacts;
		this.customers = customers;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<ContactResponse> list(UUID customerId) {
		customers.requireVisible(customerId);
		return contacts.findByCustomerIdOrderByPrimaryDescNameAscIdAsc(customerId).stream().map(ContactResponse::from).toList();
	}

	@Transactional
	public ContactResponse create(UUID customerId, ContactRequest r) {
		customers.requireVisible(customerId);
		CustomerContact c = new CustomerContact(customerId, clock.now());
		boolean first = contacts.findByCustomerIdOrderByPrimaryDescNameAscIdAsc(customerId).isEmpty();
		apply(c, r);
		if (first) {
			c.primary = true;
		}
		return save(c);
	}

	@Transactional
	public ContactResponse update(UUID customerId, UUID id, ContactRequest r) {
		customers.requireVisible(customerId);
		CustomerContact c = find(customerId, id);
		if (r.version() != null && r.version() != c.version) {
			throw ApiException.conflict("CONFLICT", "Kayıt başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
		}
		apply(c, r);
		c.updatedAt = clock.now();
		return save(c);
	}

	@Transactional
	public void delete(UUID customerId, UUID id) {
		customers.requireVisible(customerId);
		contacts.delete(find(customerId, id));
	}

	private CustomerContact find(UUID customerId, UUID id) {
		return contacts.findById(id).filter(c -> c.customerId.equals(customerId)).orElseThrow(ApiException::notFound);
	}

	private ContactResponse save(CustomerContact c) {
		if (c.primary) {
			contacts.findByCustomerIdOrderByPrimaryDescNameAscIdAsc(c.customerId).stream()
					.filter(o -> o.primary && !o.equals(c) && (c.id == null || !o.id.equals(c.id))).forEach(o -> {
						o.primary = false;
						o.updatedAt = clock.now();
					});
		}
		return ContactResponse.from(contacts.saveAndFlush(c));
	}

	private static void apply(CustomerContact c, ContactRequest r) {
		String email = r.email() == null || r.email().isBlank() ? null : r.email().trim();
		if (email != null && !EMAIL.matcher(email).matches()) {
			throw ApiException.validation("email", "Geçerli bir e-posta adresi girin.");
		}
		c.name = r.name().trim();
		c.role = r.role() == null ? Role.OTHER : r.role();
		c.email = email;
		c.phone = r.phone() == null || r.phone().isBlank() ? null : r.phone().trim();
		c.whatsapp = r.whatsApp() != null && r.whatsApp();
		c.language = r.language() == null || r.language().isBlank() ? null : r.language().trim();
		if (r.primary() != null) {
			c.primary = r.primary();
		}
	}
}
