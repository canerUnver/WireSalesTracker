package com.wiresales.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "app_user")
public class AppUser {

	@Id
	@GeneratedValue
	@UuidGenerator(style = UuidGenerator.Style.VERSION_7)
	private UUID id;

	@Column(nullable = false, length = 200)
	private String email;

	@Column(name = "full_name", nullable = false, length = 120)
	private String fullName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private Role role;

	@Column(nullable = false)
	private boolean active = true;

	@Column(name = "password_hash", nullable = false, length = 100)
	private String passwordHash;

	@Column(name = "must_change_password", nullable = false)
	private boolean mustChangePassword = true;

	@Column(name = "temporary_password_expires_at")
	private Instant temporaryPasswordExpiresAt;

	@Column(name = "password_changed_at")
	private Instant passwordChangedAt;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	@Column(name = "created_by")
	private UUID createdBy;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Version
	private int version;

	protected AppUser() {
	}

	public AppUser(String email, String fullName, Role role, String passwordHash, UUID createdBy, Instant now) {
		this.email = email;
		this.fullName = fullName;
		this.role = role;
		this.passwordHash = passwordHash;
		this.createdBy = createdBy;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public UUID getId() {
		return id;
	}

	public String getEmail() {
		return email;
	}

	public String getFullName() {
		return fullName;
	}

	public Role getRole() {
		return role;
	}

	public boolean isActive() {
		return active;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public boolean isMustChangePassword() {
		return mustChangePassword;
	}

	public Instant getTemporaryPasswordExpiresAt() {
		return temporaryPasswordExpiresAt;
	}

	public Instant getPasswordChangedAt() {
		return passwordChangedAt;
	}

	public Instant getLastLoginAt() {
		return lastLoginAt;
	}

	public UUID getCreatedBy() {
		return createdBy;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public void changeEmail(String email, Instant now) {
		this.email = email;
		touch(now);
	}

	public void changeFullName(String fullName, Instant now) {
		this.fullName = fullName;
		touch(now);
	}

	public void changeRole(Role role, Instant now) {
		this.role = role;
		touch(now);
	}

	public void changeActive(boolean active, Instant now) {
		this.active = active;
		touch(now);
	}

	/** Sets a temporary password chosen by the system (create, reset, recovery). The user must change it. */
	public void setTemporaryPassword(String passwordHash, Instant expiresAt, Instant now) {
		this.passwordHash = passwordHash;
		this.mustChangePassword = true;
		this.temporaryPasswordExpiresAt = expiresAt;
		touch(now);
	}

	/** Sets a password chosen by the user (change password). Clears the must-change flag and the expiry. */
	public void setChosenPassword(String passwordHash, Instant now) {
		this.passwordHash = passwordHash;
		this.mustChangePassword = false;
		this.temporaryPasswordExpiresAt = null;
		this.passwordChangedAt = now;
		touch(now);
	}

	/** Dev seed users get a random password that needs no forced change. */
	public void setSeedPassword(String passwordHash, Instant now) {
		this.passwordHash = passwordHash;
		this.mustChangePassword = false;
		this.temporaryPasswordExpiresAt = null;
		this.passwordChangedAt = now;
		touch(now);
	}

	/** Bootstrap manager: the configured password is used until the first login, then must change. No expiry. */
	public void setBootstrapPassword(String passwordHash, Instant now) {
		this.passwordHash = passwordHash;
		this.mustChangePassword = true;
		this.temporaryPasswordExpiresAt = null;
		touch(now);
	}

	public void markLogin(Instant now) {
		this.lastLoginAt = now;
	}

	private void touch(Instant now) {
		this.updatedAt = now;
	}
}
