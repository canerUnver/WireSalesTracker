package com.wiresales.trade;

import com.wiresales.trade.TradeDtos.CountryRuleRequest;
import com.wiresales.trade.TradeDtos.CountryRuleResponse;
import com.wiresales.trade.TradeDtos.TradeMeasureRequest;
import com.wiresales.trade.TradeDtos.TradeMeasureResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Trade measures")
public class TradeController {

	private final TradeService service;

	public TradeController(TradeService service) {
		this.service = service;
	}

	@Operation(summary = "All country rules (required documents and notes)")
	@GetMapping("/country-rules")
	public List<CountryRuleResponse> listRules() {
		return service.listRules();
	}

	@Operation(summary = "The rule of one country (empty when none is entered yet)")
	@GetMapping("/country-rules/{code}")
	public CountryRuleResponse getRule(@PathVariable String code) {
		return service.getRule(code);
	}

	@Operation(summary = "Create or replace the rule of a country (manager only)")
	@PutMapping("/country-rules/{code}")
	public CountryRuleResponse saveRule(@PathVariable String code, @Valid @RequestBody CountryRuleRequest request) {
		return service.saveRule(code, request);
	}

	@Operation(summary = "Trade measures, optional active filter")
	@GetMapping("/trade-measures")
	public List<TradeMeasureResponse> listMeasures(@RequestParam(required = false) Boolean active) {
		return service.listMeasures(active);
	}

	@Operation(summary = "One trade measure")
	@GetMapping("/trade-measures/{id}")
	public TradeMeasureResponse getMeasure(@PathVariable UUID id) {
		return service.getMeasure(id);
	}

	@Operation(summary = "Add a trade measure; scope token EU expands to the EU-27 (manager only)")
	@PostMapping("/trade-measures")
	@ResponseStatus(HttpStatus.CREATED)
	public TradeMeasureResponse createMeasure(@Valid @RequestBody TradeMeasureRequest request) {
		return service.createMeasure(request);
	}

	@Operation(summary = "Change a trade measure (manager only)")
	@PutMapping("/trade-measures/{id}")
	public TradeMeasureResponse updateMeasure(@PathVariable UUID id, @Valid @RequestBody TradeMeasureRequest request) {
		return service.updateMeasure(id, request);
	}

	@Operation(summary = "Delete a trade measure (manager only)")
	@DeleteMapping("/trade-measures/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteMeasure(@PathVariable UUID id) {
		service.deleteMeasure(id);
	}
}
