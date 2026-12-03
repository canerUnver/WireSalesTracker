package com.wiresales.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Request and response bodies of the user endpoints. Passwords and hashes are never part of a user response. */
public final class UserDtos {

	private UserDtos() {
	}

	public record CreateUserRequest(
			@NotBlank @Size(max = 200) String email,
			@NotBlank @Size(max = 200) String fullName,
			@NotNull Role role) {
	}

	/** All fields optional; null means unchanged. {@code reassignOpenQuotesTo} is used only when deactivating. */
	public record UpdateUserRequest(
			@Size(max = 200) String fullName,
			@Size(max = 200) String email,
			Role role,
			Boolean active,
			UUID reassignOpenQuotesTo) {
	}

	/** Returned once by create and reset-password. The temporary password cannot be read again. */
	public record UserWithTemporaryPassword(UserResponse user, String temporaryPassword) {
	}

	public record UpdateUserResponse(UserResponse user, int reassignedQuoteCount) {
	}

	/** For filters and owner names. Inactive users appear only with includeInactive and are marked active=false. */
	public record UserOption(UUID id, String fullName, boolean active) {
	}

	public record OpenQuoteCountResponse(int count) {
	}
}
