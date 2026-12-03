package com.wiresales.quote;

import com.wiresales.quote.PriceApprovalDtos.ApprovalPage;
import com.wiresales.quote.PriceApprovalDtos.ApprovalRequest;
import com.wiresales.quote.PriceApprovalDtos.ApprovalResponse;
import com.wiresales.quote.PriceApprovalDtos.DecisionRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Price approvals")
public class PriceApprovalController {

	private final PriceApprovalService service;

	public PriceApprovalController(PriceApprovalService service) {
		this.service = service;
	}

	@Operation(summary = "Ask the manager to approve the below-floor lines of an own quote")
	@PostMapping("/quotes/{id}/price-approval")
	@ResponseStatus(HttpStatus.CREATED)
	public ApprovalResponse request(@PathVariable UUID id, @Valid @RequestBody ApprovalRequest request) {
		return service.request(id, request);
	}

	@Operation(summary = "Price approval requests, paged (page 0-based, size max 200, default 50). Optional filters: status, "
			+ "quoteId, repId, country (customer's country), q (customer name, quote no or reason, Turkish-insensitive). "
			+ "sort = createdAt|total|tons|maxDiscount|decidedAt with ,asc or ,desc; default: PENDING createdAt,asc, "
			+ "APPROVED/REJECTED decidedAt,desc, no status createdAt,desc. A rep sees own requests, a manager all")
	@GetMapping("/price-approvals")
	public ApprovalPage list(@RequestParam(required = false) PriceApproval.Status status,
			@RequestParam(required = false) UUID quoteId, @RequestParam(required = false) UUID repId,
			@RequestParam(required = false) String country, @RequestParam(required = false) String q,
			@RequestParam(required = false) String sort, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
		return service.list(status, quoteId, repId, country, q, sort, Math.max(0, page), Math.min(200, Math.max(1, size)));
	}

	@Operation(summary = "Approve a PENDING request (manager only)")
	@PostMapping("/price-approvals/{id}/approve")
	public ApprovalResponse approve(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest request) {
		return service.decide(id, true, request);
	}

	@Operation(summary = "Reject a PENDING request, note required (manager only)")
	@PostMapping("/price-approvals/{id}/reject")
	public ApprovalResponse reject(@PathVariable UUID id, @Valid @RequestBody(required = false) DecisionRequest request) {
		return service.decide(id, false, request);
	}
}
