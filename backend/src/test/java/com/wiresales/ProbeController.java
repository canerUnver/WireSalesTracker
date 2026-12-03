package com.wiresales;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only stand-in for a future owned feature (quotes). Shows how the shared auth helpers are used and lets the
 * integration tests check the 401/403/404 rules. Records live in memory.
 */
@RestController
@RequestMapping("/api/test-probe")
class ProbeController {

	private final Map<UUID, UUID> ownerByRecord = new ConcurrentHashMap<>();
	private final OwnershipGuard guard;
	private final CurrentUserProvider currentUser;

	ProbeController(OwnershipGuard guard, CurrentUserProvider currentUser) {
		this.guard = guard;
		this.currentUser = currentUser;
	}

	record CreateBody(UUID ownerId) {
	}

	record OwnerBody(UUID ownerId) {
	}

	@PostMapping("/records")
	Map<String, Object> create(@RequestBody CreateBody ignoredOwnerFromClient) {
		UUID id = UUID.randomUUID();
		UUID owner = guard.ownerForNewRecord();
		ownerByRecord.put(id, owner);
		return Map.of("id", id, "ownerId", owner);
	}

	@GetMapping("/records/{id}")
	Map<String, Object> get(@PathVariable UUID id) {
		UUID owner = ownerByRecord.get(id);
		if (owner == null || !guard.canSee(owner)) {
			throw guard.notFound();
		}
		return Map.of("id", id, "ownerId", owner);
	}

	@PutMapping("/records/{id}/owner")
	Map<String, Object> reassign(@PathVariable UUID id, @RequestBody OwnerBody body) {
		guard.requireCanChangeOwner();
		if (!ownerByRecord.containsKey(id)) {
			throw ApiException.notFound();
		}
		ownerByRecord.put(id, body.ownerId());
		return Map.of("id", id, "ownerId", body.ownerId());
	}

	@GetMapping("/manager-only")
	Map<String, Object> managerOnly() {
		currentUser.requireManager();
		return Map.of("ok", true);
	}

	@GetMapping("/job-actor")
	Map<String, Object> jobActor() {
		return currentUser.callAsSystem(() -> {
			var actor = currentUser.actorIdOrNull();
			return Map.of("isSystem", currentUser.isSystem(), "actorIsNull", actor == null);
		});
	}
}
