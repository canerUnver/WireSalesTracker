package com.wiresales.target;

import com.wiresales.target.TargetDtos.TargetRequest;
import com.wiresales.target.TargetDtos.TargetResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/targets")
@Tag(name = "Targets")
public class TargetController {

	private final TargetService service;

	public TargetController(TargetService service) {
		this.service = service;
	}

	@Operation(summary = "Set (create or replace) the target of a rep for a month, yyyy-MM (manager only)")
	@PutMapping("/{repId}/{month}")
	public TargetResponse put(@PathVariable UUID repId, @PathVariable String month,
			@Valid @RequestBody TargetRequest request) {
		return service.put(repId, month, request);
	}

	@Operation(summary = "Targets of a year (default: current); a rep sees own, a manager all and may filter by repId")
	@GetMapping
	public List<TargetResponse> list(@RequestParam(required = false) Integer year,
			@RequestParam(required = false) UUID repId) {
		return service.list(year, repId);
	}
}
