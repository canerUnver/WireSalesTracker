package com.wiresales.pricing;

import com.wiresales.pricing.PricingDtos.BaseRequest;
import com.wiresales.pricing.PricingDtos.BaseResponse;
import com.wiresales.pricing.PricingDtos.ExtraRequest;
import com.wiresales.pricing.PricingDtos.ExtraResponse;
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
@RequestMapping("/api/pricing")
@Tag(name = "Pricing")
public class PricingController {

	private final PricingService service;

	public PricingController(PricingService service) {
		this.service = service;
	}

	@Operation(summary = "Base prices per ton with history; current = latest validFrom up to today")
	@GetMapping("/base")
	public List<BaseResponse> listBases() {
		return service.listBases();
	}

	@Operation(summary = "Add a base price valid from a date (manager only)")
	@PostMapping("/base")
	@ResponseStatus(HttpStatus.CREATED)
	public BaseResponse createBase(@Valid @RequestBody BaseRequest request) {
		return service.createBase(request);
	}

	@Operation(summary = "Change a base price row (manager only)")
	@PutMapping("/base/{id}")
	public BaseResponse updateBase(@PathVariable UUID id, @Valid @RequestBody BaseRequest request) {
		return service.updateBase(id, request);
	}

	@Operation(summary = "Delete a base price row (manager only)")
	@DeleteMapping("/base/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteBase(@PathVariable UUID id) {
		service.deleteBase(id);
	}

	@Operation(summary = "Price extras per ton (diameter, coating, zinc class, packing, small lot, other)")
	@GetMapping("/extras")
	public List<ExtraResponse> listExtras() {
		return service.listExtras();
	}

	@Operation(summary = "Add a price extra (manager only)")
	@PostMapping("/extras")
	@ResponseStatus(HttpStatus.CREATED)
	public ExtraResponse createExtra(@Valid @RequestBody ExtraRequest request) {
		return service.createExtra(request);
	}

	@Operation(summary = "Change a price extra (manager only)")
	@PutMapping("/extras/{id}")
	public ExtraResponse updateExtra(@PathVariable UUID id, @Valid @RequestBody ExtraRequest request) {
		return service.updateExtra(id, request);
	}

	@Operation(summary = "Delete a price extra (manager only)")
	@DeleteMapping("/extras/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteExtra(@PathVariable UUID id) {
		service.deleteExtra(id);
	}
}
