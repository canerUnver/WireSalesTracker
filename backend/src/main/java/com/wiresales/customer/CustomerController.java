package com.wiresales.customer;

import com.wiresales.customer.CustomerDtos.CreateCustomerRequest;
import com.wiresales.customer.CustomerDtos.CustomerResponse;
import com.wiresales.customer.CustomerDtos.ReassignCustomerRequest;
import com.wiresales.customer.CustomerDtos.ReassignCustomerResponse;
import com.wiresales.customer.CustomerDtos.UpdateCustomerRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customers")
@Tag(name = "Customers")
public class CustomerController {

	private final CustomerService service;

	public CustomerController(CustomerService service) {
		this.service = service;
	}

	@Operation(summary = "Search or browse customers (default sort name, Turkish collation), 50 per page also with q. "
			+ "Optional q (2+ characters searches), page (0-based), size (max 200); filters countryCode, segment, ownerId "
			+ "(manager only, ignored for a rep), openQuotes (true/false) and lastQuote (D30, D90, OVER_180, NEVER); "
			+ "sort (name, country, lastQuoteAt, lastWonAt, openQuoteCount, wonTons12m) and dir (asc, desc). Each item "
			+ "has openQuoteCount, lastQuoteAt, lastWonAt, wonTons12m(+Incomplete). The total is in the X-Total-Count "
			+ "header. A rep sees own customers, a manager all.")
	@GetMapping
	public ResponseEntity<List<CustomerResponse>> search(@RequestParam(name = "q", defaultValue = "") String q,
			@RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size,
			@RequestParam(required = false) String countryCode, @RequestParam(required = false) Customer.Segment segment,
			@RequestParam(required = false) UUID ownerId, @RequestParam(required = false) Boolean openQuotes,
			@RequestParam(required = false) CustomerNamePaging.LastQuote lastQuote,
			@RequestParam(required = false) String sort, @RequestParam(required = false) String dir) {
		CustomerService.CustomerList result = service.search(q, page, size, new CustomerService.ListParams(countryCode,
				segment, ownerId, openQuotes, lastQuote, sort, dir));
		return ResponseEntity.ok().header("X-Total-Count", String.valueOf(result.total())).body(result.items());
	}

	@Operation(summary = "Countries and segments present among the customers the caller can see (filter drop-downs)")
	@GetMapping("/filter-options")
	public CustomerService.FilterOptions filterOptions() {
		return service.filterOptions();
	}

	@Operation(summary = "Quick-create a customer owned by the caller. 409 DUPLICATE_CUSTOMER: existingCustomerId if it is the caller's own, only ownerName if another rep owns it")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public CustomerResponse create(@Valid @RequestBody CreateCustomerRequest request) {
		return service.create(request);
	}

	@Operation(summary = "Get one customer")
	@GetMapping("/{id}")
	public CustomerResponse get(@PathVariable UUID id) {
		return service.get(id);
	}

	@Operation(summary = "Edit or rename a customer (owner or manager; another rep's customer is 404). 409 DUPLICATE_CUSTOMER, CUSTOMER_HAS_OPEN_TRY_QUOTES or CONFLICT (stale version)")
	@PatchMapping("/{id}")
	public CustomerResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateCustomerRequest request) {
		return service.update(id, request);
	}

	@Operation(summary = "Reassign a customer and its open quotes to another active user (manager only)")
	@PostMapping("/{id}/reassign")
	public ReassignCustomerResponse reassign(@PathVariable UUID id, @Valid @RequestBody ReassignCustomerRequest request) {
		return service.reassign(id, request.ownerId());
	}
}
