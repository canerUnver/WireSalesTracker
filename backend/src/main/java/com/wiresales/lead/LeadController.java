package com.wiresales.lead;

import com.wiresales.common.CsvResponse;
import com.wiresales.lead.Lead.LeadStatus;
import com.wiresales.lead.LeadDtos.ConvertLeadResponse;
import com.wiresales.lead.LeadDtos.CreateLeadRequest;
import com.wiresales.lead.LeadDtos.DiscardLeadRequest;
import com.wiresales.lead.LeadDtos.LeadPage;
import com.wiresales.lead.LeadDtos.LeadResponse;
import com.wiresales.lead.LeadDtos.ReassignLeadRequest;
import com.wiresales.lead.LeadDtos.UpdateLeadRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
@RequestMapping("/api/leads")
@Tag(name = "Leads")
public class LeadController {

	private static final int MAX_PAGE_SIZE = 200;

	private final LeadService service;

	public LeadController(LeadService service) {
		this.service = service;
	}

	@Operation(summary = "Create a lead owned by the caller")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public LeadResponse create(@Valid @RequestBody CreateLeadRequest request) {
		return service.create(request);
	}

	@Operation(summary = "List leads (a rep sees own, a manager all and may filter by ownerId); filters status and overdue")
	@GetMapping
	public ResponseEntity<?> list(@RequestParam(required = false) LeadStatus status,
			@RequestParam(defaultValue = "false") boolean overdue, @RequestParam(required = false) UUID ownerId,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
			@RequestParam(required = false) String format) {
		if (CsvResponse.isCsv(format)) {
			return CsvResponse.of("leads.csv", service.list(status, overdue, ownerId, 0, 100_000).items(), LeadResponse.class);
		}
		return ResponseEntity.ok(service.list(status, overdue, ownerId, Math.max(0, page), Math.min(MAX_PAGE_SIZE, Math.max(1, size))));
	}

	@Operation(summary = "Get one lead (404 for another rep's lead)")
	@GetMapping("/{id}")
	public LeadResponse get(@PathVariable UUID id) {
		return service.get(id);
	}

	@Operation(summary = "Partial update of an OPEN lead (null = unchanged, blank text clears)")
	@PatchMapping("/{id}")
	public LeadResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateLeadRequest request) {
		return service.update(id, request);
	}

	@Operation(summary = "Convert an OPEN lead into a customer (duplicate-customer rule applies; lead becomes CONVERTED)")
	@PostMapping("/{id}/convert")
	public ConvertLeadResponse convert(@PathVariable UUID id) {
		return service.convert(id);
	}

	@Operation(summary = "Discard an OPEN lead with a reason")
	@PostMapping("/{id}/discard")
	public LeadResponse discard(@PathVariable UUID id, @Valid @RequestBody DiscardLeadRequest request) {
		return service.discard(id, request.reason());
	}

	@Operation(summary = "Reassign an OPEN lead to another active user (manager only)")
	@PostMapping("/{id}/reassign")
	public LeadResponse reassign(@PathVariable UUID id, @Valid @RequestBody ReassignLeadRequest request) {
		return service.reassign(id, request.ownerId());
	}
}
