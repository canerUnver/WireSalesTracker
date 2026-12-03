package com.wiresales.customer;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.Customer.Segment;
import com.wiresales.customer.CustomerDtos.CreateCustomerRequest;
import com.wiresales.customer.CustomerDtos.CustomerResponse;
import com.wiresales.customer.CustomerDtos.ReassignCustomerResponse;
import com.wiresales.quote.QuoteReassigner;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.time.LocalDate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import com.wiresales.customer.CustomerDtos.UpdateCustomerRequest;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.quote.QuoteRepository;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer search, quick-create, edit and reassign. A customer belongs to exactly one rep: a rep sees and edits only
 * their own customers, a manager sees and edits all.
 */
@Service
public class CustomerService {

	private static final Set<String> ISO_COUNTRIES = new HashSet<>(Arrays.asList(Locale.getISOCountries()));

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
	private static final String TURKEY = "TR";
	private static final Set<QuoteStatus> OPEN_STATUSES = Set.of(QuoteStatus.DRAFT, QuoteStatus.SENT,
			QuoteStatus.NEGOTIATING);

	private final CustomerRepository customers;
	private final QuoteRepository quotes;
	private final UserRepository users;
	private final QuoteReassigner reassigner;
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public CustomerService(CustomerRepository customers, QuoteRepository quotes, UserRepository users,
			QuoteReassigner reassigner, OwnershipGuard guard, CurrentUserProvider currentUser, BusinessClock clock) {
		this.customers = customers;
		this.quotes = quotes;
		this.users = users;
		this.reassigner = reassigner;
		this.guard = guard;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/** One page of customers and the total number of matches. */
	public record CustomerList(List<CustomerResponse> items, long total) {
	}

	/**
	 * Optional list filters and sort (all null = unfiltered, by name). {@code ownerId} is honoured for a manager only; a
	 * rep is always limited to own customers. {@code sort}: name, country, lastQuoteAt, lastWonAt, openQuoteCount,
	 * wonTons12m; {@code dir}: asc or desc.
	 */
	public record ListParams(String countryCode, Segment segment, UUID ownerId, Boolean openQuotes,
			CustomerNamePaging.LastQuote lastQuote, String sort, String dir) {

		public static ListParams none() {
			return new ListParams(null, null, null, null, null, null, null);
		}
	}

	/** Countries and segments present among the customers the caller can see (for the filter drop-downs). */
	public record FilterOptions(List<String> countries, List<String> segments) {
	}

	private static final Map<String, CustomerNamePaging.SortKey> SORT_KEYS = Map.of("name", CustomerNamePaging.SortKey.NAME,
			"country", CustomerNamePaging.SortKey.COUNTRY, "lastQuoteAt", CustomerNamePaging.SortKey.LAST_QUOTE_AT,
			"lastWonAt", CustomerNamePaging.SortKey.LAST_WON_AT, "openQuoteCount", CustomerNamePaging.SortKey.OPEN_QUOTE_COUNT,
			"wonTons12m", CustomerNamePaging.SortKey.WON_TONS_12M);

	public CustomerList search(String query, Integer page, Integer size) {
		return search(query, page, size, ListParams.none());
	}

	/**
	 * Search and browse, sorted by name (Turkish collation) unless another key is asked for. A text of at least 2
	 * characters is a "contains" search on the normalized name; no text, or 1 character, browses all visible customers
	 * (a 1-character text still filters). The default page size is 50 with or without text (search is paged like the
	 * browse list). A rep sees only own customers (filtered in the query); a manager sees all. Size is capped at 200.
	 * Filters, sorting and paging happen in PostgreSQL (ICU collation tr_icu, ties by id in java.util.UUID order), so
	 * only one page of entities is loaded. Each item carries open quote count, last quote date, last order date and the
	 * 12-month won tons.
	 */
	@Transactional(readOnly = true)
	public CustomerList search(String query, Integer page, Integer size, ListParams params) {
		String q = query == null ? "" : query.trim();
		int pageSize = Math.min(200, Math.max(1, size != null ? size : 50));
		int pageNo = Math.max(0, page == null ? 0 : page);
		CustomerNamePaging.SortKey sort = sortKey(params.sort());
		boolean desc = descending(params.dir());
		String key = null;
		if (!q.isEmpty()) {
			key = CustomerNameNormalizer.searchKey(q);
			if (key.isEmpty()) {
				return new CustomerList(List.of(), 0);
			}
		}
		UUID onlyOwn = guard.visibleOwnerId().orElse(params.ownerId());
		String country = params.countryCode() == null || params.countryCode().isBlank() ? null
				: params.countryCode().trim().toUpperCase(Locale.ROOT);
		CustomerNamePaging.Filter filter = new CustomerNamePaging.Filter(onlyOwn, key, country,
				params.segment() == null ? null : params.segment().name(), params.openQuotes(), params.lastQuote());
		LocalDate today = clock.today();
		long total = customers.count(filter, today);
		List<UUID> ids = customers.pageIds(filter, sort, desc, today, pageSize, (long) pageNo * pageSize);
		Map<UUID, Customer> byId = new java.util.HashMap<>();
		customers.findAllById(ids).forEach(c -> byId.put(c.getId(), c));
		List<Customer> slice = ids.stream().map(byId::get).filter(Objects::nonNull).toList();
		return new CustomerList(responses(slice, customers.stats(ids, today)), total);
	}

	@Transactional(readOnly = true)
	public FilterOptions filterOptions() {
		UUID onlyOwn = guard.visibleOwnerId().orElse(null);
		return new FilterOptions(customers.countries(onlyOwn), customers.segments(onlyOwn));
	}

	private static CustomerNamePaging.SortKey sortKey(String sort) {
		if (sort == null || sort.isBlank()) {
			return CustomerNamePaging.SortKey.NAME;
		}
		CustomerNamePaging.SortKey key = SORT_KEYS.get(sort.trim());
		if (key == null) {
			throw ApiException.validation("sort",
					"Geçersiz sıralama alanı. İzin verilenler: " + SORT_KEYS.keySet().stream().sorted().toList());
		}
		return key;
	}

	private static boolean descending(String dir) {
		if (dir == null || dir.isBlank()) {
			return false;
		}
		return switch (dir.trim().toLowerCase(Locale.ROOT)) {
			case "asc" -> false;
			case "desc" -> true;
			default -> throw ApiException.validation("dir", "Geçersiz sıralama yönü; asc veya desc olmalıdır.");
		};
	}

	private CustomerResponse respond(Customer c) {
		String owner = users.findById(c.getOwnerId()).map(AppUser::getFullName).orElse(null);
		return CustomerResponse.from(c, owner);
	}

	private List<CustomerResponse> responses(List<Customer> list, Map<UUID, CustomerNamePaging.Stats> stats) {
		Map<UUID, String> names = new java.util.HashMap<>();
		users.findAllById(list.stream().map(Customer::getOwnerId).collect(java.util.stream.Collectors.toSet()))
				.forEach(u -> names.put(u.getId(), u.getFullName()));
		return list.stream().map(c -> CustomerResponse.from(c, names.get(c.getOwnerId()), stats.get(c.getId()))).toList();
	}

	@Transactional(readOnly = true)
	public CustomerResponse get(UUID id) {
		// The detail page shows the same quote statistics as the list row (open quotes, last quote, last win, 12-month tons).
		Customer c = requireVisible(id);
		return responses(List.of(c), customers.stats(List.of(c.getId()), clock.today())).get(0);
	}

	/**
	 * The customer if the current user may see it (own for a rep, any for a manager); 404 NOT_FOUND otherwise, with the
	 * same body as a missing id. Used by quote creation, update, duplicate and pre-fill.
	 */
	@Transactional(readOnly = true)
	public Customer requireVisible(UUID id) {
		Specification<Customer> byId = (root, query, cb) -> cb.equal(root.get("id"), id);
		return customers.findOne(guard.<Customer>visibleTo("ownerId").and(byId)).orElseThrow(guard::notFound);
	}

	/**
	 * Manager only (403 for reps). Moves the customer and its DRAFT/SENT/NEGOTIATING quotes to another active user in one
	 * transaction, one REASSIGN activity per moved quote. WON/LOST/EXPIRED quotes keep their owner.
	 */
	@Transactional
	public ReassignCustomerResponse reassign(UUID id, UUID newOwnerId) {
		guard.requireCanChangeOwner();
		Customer customer = customers.findById(id).orElseThrow(ApiException::notFound);
		boolean validTarget = users.findById(newOwnerId).map(AppUser::isActive).orElse(false);
		if (!validTarget) {
			throw invalidTarget("Yeni sahip aktif bir kullanıcı olmalıdır.");
		}
		if (newOwnerId.equals(customer.getOwnerId())) {
			throw invalidTarget("Müşteri zaten bu kullanıcıya ait.");
		}
		int moved = reassigner.reassignCustomer(customer, newOwnerId, currentUser.id());
		return new ReassignCustomerResponse(respond(customer), moved);
	}

	private static ApiException invalidTarget(String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REASSIGN_TARGET", message);
	}

	@Transactional
	public CustomerResponse create(CreateCustomerRequest request) {
		return create(request, guard.ownerForNewRecord());
	}

	/** Quick-create for a given owner (lead conversion creates the customer for the lead's owner). */
	@Transactional
	public CustomerResponse create(CreateCustomerRequest request, UUID ownerId) {
		String name = request.name().trim();
		if (name.isEmpty()) {
			throw ApiException.validation("name", "Ad zorunludur.");
		}
		String country = request.countryCode().trim().toUpperCase(Locale.ROOT);
		if (!ISO_COUNTRIES.contains(country)) {
			throw ApiException.validation("countryCode", "İki harfli ülke kodu olmalıdır (örn. TR veya DE).");
		}
		String normalized = CustomerNameNormalizer.normalize(name);
		if (normalized.isEmpty()) {
			throw ApiException.validation("name", "Ad, yalnızca şirket türü ekinden (Ltd, GmbH vb.) oluşamaz.");
		}
		var existing = customers.findByCountryCodeAndNormalizedName(country, normalized);
		if (existing.isPresent()) {
			throw duplicate(existing.get());
		}
		// A race between two identical creates is caught by the unique index and mapped to DUPLICATE_CUSTOMER without
		// details (GlobalExceptionHandler), so it cannot leak the other rep's customer.
		Customer customer = new Customer(name, normalized, country, blankToNull(request.contactName()),
				blankToNull(request.contactEmail()), blankToNull(request.contactPhone()), ownerId, clock.now());
		customer.setSource(request.source(), blankToNull(request.sourceDetail()));
		customer.setSegmentAndGroup(request.segment(), blankToNull(request.groupName()));
		return respond(customers.saveAndFlush(customer));
	}

	/**
	 * Partial update (rename, country, contacts) by the owner or a manager; another rep's customer is 404. The
	 * password-change gate is applied by the security filter. Assumption: a JSON null means "unchanged" (it cannot be
	 * told apart from a missing field), a blank contact string clears the value.
	 */
	@Transactional
	public CustomerResponse update(UUID id, UpdateCustomerRequest request) {
		Customer customer = requireVisible(id);
		if (request.version() != null && request.version() != customer.getVersion()) {
			throw ApiException.conflict("CONFLICT", "Kayıt başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
		}
		String name = customer.getName();
		if (request.name() != null) {
			name = request.name().trim();
			if (name.isEmpty()) {
				throw ApiException.validation("name", "Ad zorunludur.");
			}
		}
		String country = customer.getCountryCode();
		if (request.countryCode() != null) {
			country = request.countryCode().trim().toUpperCase(Locale.ROOT);
			if (!ISO_COUNTRIES.contains(country)) {
				throw ApiException.validation("countryCode", "İki harfli ülke kodu olmalıdır (örn. TR veya DE).");
			}
		}
		String contactName = request.contactName() == null ? customer.getContactName() : blankToNull(request.contactName());
		String contactEmail = request.contactEmail() == null ? customer.getContactEmail()
				: blankToNull(request.contactEmail());
		if (contactEmail != null && !EMAIL.matcher(contactEmail).matches()) {
			throw ApiException.validation("contactEmail", "Geçerli bir e-posta adresi girin.");
		}
		String contactPhone = request.contactPhone() == null ? customer.getContactPhone()
				: blankToNull(request.contactPhone());

		String normalized = CustomerNameNormalizer.normalize(name);
		if (normalized.isEmpty()) {
			throw ApiException.validation("name", "Ad, yalnızca şirket türü ekinden (Ltd, GmbH vb.) oluşamaz.");
		}
		boolean keyChanged = !country.equals(customer.getCountryCode()) || !normalized.equals(customer.getNormalizedName());
		if (keyChanged) {
			// Renaming to its own normalized name (case or legal suffix only) finds this very customer: allowed.
			var existing = customers.findByCountryCodeAndNormalizedName(country, normalized);
			if (existing.isPresent() && !existing.get().getId().equals(id)) {
				throw duplicate(existing.get());
			}
		}
		if (!country.equals(customer.getCountryCode()) && !TURKEY.equals(country)) {
			// TRY quotes are for Turkish customers only; sent/closed quotes keep their stored data and do not block.
			List<String> blocking = quotes.findQuoteNos(id, Currency.TRY, OPEN_STATUSES);
			if (!blocking.isEmpty()) {
				throw new ApiException(HttpStatus.CONFLICT, "CUSTOMER_HAS_OPEN_TRY_QUOTES",
						"Bu müşterinin TL cinsinden açık teklifleri var. Müşteriyi yurt dışına taşımadan önce bu teklifleri kapatın veya değiştirin.",
						Map.of("quoteNumbers", blocking));
			}
		}
		Segment segment = request.segment() == null ? customer.getSegment() : request.segment();
		String groupName = request.groupName() == null ? customer.getGroupName() : blankToNull(request.groupName());
		boolean extrasChanged = segment != customer.getSegment() || !Objects.equals(groupName, customer.getGroupName());
		boolean changed = extrasChanged || keyChanged || !name.equals(customer.getName())
				|| !Objects.equals(contactName, customer.getContactName())
				|| !Objects.equals(contactEmail, customer.getContactEmail())
				|| !Objects.equals(contactPhone, customer.getContactPhone());
		if (changed) {
			customer.setSegmentAndGroup(segment, groupName);
			customer.applyEdit(name, normalized, country, contactName, contactEmail, contactPhone,
					currentUser.actorIdOrNull(), clock.now());
			// Flush so a version clash or a unique-index race surfaces here (mapped to 409 by the exception handler).
			customers.saveAndFlush(customer);
		}
		return respond(customer);
	}

	/**
	 * Own customer (or caller is a manager): the id is returned so the app can open it. Another rep's customer: only the
	 * owner's name, so the rep knows whom to ask without seeing any customer data.
	 */
	private ApiException duplicate(Customer existing) {
		if (guard.canSee(existing.getOwnerId())) {
			return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_CUSTOMER",
					"Bu ülkede aynı adla kayıtlı bir müşteri zaten var.",
					Map.of("existingCustomerId", existing.getId().toString()));
		}
		String ownerName = users.findById(existing.getOwnerId()).map(AppUser::getFullName).orElse("başka bir temsilci");
		return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_CUSTOMER",
				"Bu ülkede aynı adla kayıtlı bir müşteri zaten var ve başka bir temsilciye ait.",
				Map.of("ownerName", ownerName));
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
