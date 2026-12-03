package com.wiresales.auth;

import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Request and response bodies of the auth endpoints. */
public final class AuthDtos {

	private AuthDtos() {
	}

	public record LoginRequest(
			@NotBlank @Size(max = 200) String email,
			@NotBlank @Size(max = 1000) String password,
			@Size(max = 100) String deviceName) {
	}

	/** Used by refresh and logout. */
	public record TokenRequest(@NotBlank @Size(max = 200) String refreshToken) {
	}

	/**
	 * {@code refreshToken} is the caller's current refresh token. It keeps this session alive while all other sessions
	 * are revoked. If it is missing, every session of the user ends, including this one.
	 */
	public record ChangePasswordRequest(
			@NotBlank @Size(max = 1000) String currentPassword,
			@NotBlank @Size(max = 1000) String newPassword,
			@Size(max = 200) String refreshToken) {
	}

	public record SessionUser(UUID id, String email, String fullName, Role role, boolean mustChangePassword) {

		static SessionUser from(AppUser u) {
			return new SessionUser(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.isMustChangePassword());
		}
	}

	/** Tokens are returned by login and refresh. The access token lives in app memory, the refresh token in secure storage. */
	public record AuthResponse(String accessToken, long accessTokenExpiresInSeconds, String refreshToken,
			SessionUser user) {
	}
}
