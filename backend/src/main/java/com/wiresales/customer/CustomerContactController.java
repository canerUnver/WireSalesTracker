package com.wiresales.customer;

import com.wiresales.customer.CustomerDtos.ContactRequest;
import com.wiresales.customer.CustomerDtos.ContactResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customers/{customerId}/contacts")
@Tag(name = "Customers")
public class CustomerContactController {

	private final CustomerContactService service;

	public CustomerContactController(CustomerContactService service) {
		this.service = service;
	}

	@Operation(summary = "List the contacts of a customer, primary first (owner or manager)")
	@GetMapping
	public List<ContactResponse> list(@PathVariable UUID customerId) {
		return service.list(customerId);
	}

	@Operation(summary = "Add a contact; at most one is primary (the first one is primary automatically)")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public ContactResponse create(@PathVariable UUID customerId, @Valid @RequestBody ContactRequest request) {
		return service.create(customerId, request);
	}

	@Operation(summary = "Replace a contact (optional version for the stale check)")
	@PutMapping("/{id}")
	public ContactResponse update(@PathVariable UUID customerId, @PathVariable UUID id,
			@Valid @RequestBody ContactRequest request) {
		return service.update(customerId, id, request);
	}

	@Operation(summary = "Delete a contact")
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable UUID customerId, @PathVariable UUID id) {
		service.delete(customerId, id);
	}
}
