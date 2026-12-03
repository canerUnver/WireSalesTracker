package com.wiresales.user;

import com.wiresales.user.UserDtos.CreateUserRequest;
import com.wiresales.user.UserDtos.OpenQuoteCountResponse;
import com.wiresales.user.UserDtos.UpdateUserRequest;
import com.wiresales.user.UserDtos.UpdateUserResponse;
import com.wiresales.user.UserDtos.UserOption;
import com.wiresales.user.UserDtos.UserWithTemporaryPassword;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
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
@RequestMapping("/api/users")
@Tag(name = "Users")
public class UserController {

	private final UserService service;

	public UserController(UserService service) {
		this.service = service;
	}

	@Operation(summary = "List users (manager only), sorted by name")
	@GetMapping
	public List<UserResponse> list(@RequestParam(required = false) Boolean active,
			@RequestParam(required = false) Role role) {
		return service.list(active, role);
	}

	@Operation(summary = "Users for filters and owner names (any logged-in user)")
	@GetMapping("/options")
	public List<UserOption> options(@RequestParam(defaultValue = "false") boolean includeInactive) {
		return service.options(includeInactive);
	}

	@Operation(summary = "Create a user (manager only); returns the temporary password once")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public UserWithTemporaryPassword create(@Valid @RequestBody CreateUserRequest request) {
		return service.create(request);
	}

	@Operation(summary = "Change name, email, role or active (manager only); optional reassign on deactivation")
	@PatchMapping("/{id}")
	public UpdateUserResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest request) {
		return service.update(id, request);
	}

	@Operation(summary = "Number of open quotes of a user, for the deactivate dialog (manager only)")
	@GetMapping("/{id}/open-quote-count")
	public OpenQuoteCountResponse openQuoteCount(@PathVariable UUID id) {
		return service.openQuoteCount(id);
	}

	@Operation(summary = "Reset a password (manager only); returns the temporary password once")
	@PostMapping("/{id}/reset-password")
	public UserWithTemporaryPassword resetPassword(@PathVariable UUID id) {
		return service.resetPassword(id);
	}
}
