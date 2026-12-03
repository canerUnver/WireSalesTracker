package com.wiresales.setting;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings")
public class SettingController {

	public record UpdateSettingRequest(@NotNull String value) {
	}

	private final SettingService service;

	public SettingController(SettingService service) {
		this.service = service;
	}

	/** Any logged-in user can read settings. */
	@GetMapping
	public List<SettingResponse> list() {
		return service.list();
	}

	/** Manager only. */
	@PutMapping("/{key}")
	public SettingResponse update(@PathVariable String key, @Valid @RequestBody UpdateSettingRequest request) {
		return service.update(key, request.value());
	}
}
