package com.wiresales.auth;

import com.wiresales.user.Role;
import java.util.UUID;

/** The authenticated user of the current request, loaded from the database (cached 60 s), never from the token. */
public record CurrentUser(UUID id, String fullName, Role role, boolean active, boolean mustChangePassword) {

	public boolean isManager() {
		return role == Role.MANAGER;
	}
}
