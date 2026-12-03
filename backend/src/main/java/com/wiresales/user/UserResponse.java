package com.wiresales.user;

import java.time.Instant;
import java.util.UUID;

public record UserResponse(UUID id, String email, String fullName, Role role, boolean active,
		boolean mustChangePassword, Instant lastLoginAt, Instant createdAt) {

	public static UserResponse from(AppUser u) {
		return new UserResponse(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.isActive(),
				u.isMustChangePassword(), u.getLastLoginAt(), u.getCreatedAt());
	}
}
