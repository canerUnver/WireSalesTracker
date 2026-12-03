package com.wiresales.user;

import com.wiresales.auth.CurrentUser;
import com.wiresales.auth.CurrentUserCache;
import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.LoginAttemptService;
import com.wiresales.auth.PasswordService;
import com.wiresales.auth.RefreshTokenRepository;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.setting.AuthSettings;
import com.wiresales.user.UserDtos.CreateUserRequest;
import com.wiresales.user.UserDtos.OpenQuoteCountResponse;
import com.wiresales.user.UserDtos.UpdateUserRequest;
import com.wiresales.user.UserDtos.UpdateUserResponse;
import com.wiresales.user.UserDtos.UserOption;
import com.wiresales.user.UserDtos.UserWithTemporaryPassword;
import java.text.Collator;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * User management. Everything except {@link #me()} and {@link #options(boolean)} is manager-only (403 FORBIDDEN).
 * Users are never deleted, only deactivated.
 */
@Service
public class UserService {

	private final UserRepository users;
	private final RefreshTokenRepository tokens;
	private final PasswordService passwords;
	private final CurrentUserProvider currentUser;
	private final CurrentUserCache userCache;
	private final LoginAttemptService attempts;
	private final OpenQuoteReassigner reassigner;
	private final AuthSettings settings;
	private final BusinessClock clock;

	public UserService(UserRepository users, RefreshTokenRepository tokens, PasswordService passwords,
			CurrentUserProvider currentUser, CurrentUserCache userCache, LoginAttemptService attempts,
			OpenQuoteReassigner reassigner, AuthSettings settings, BusinessClock clock) {
		this.users = users;
		this.tokens = tokens;
		this.passwords = passwords;
		this.currentUser = currentUser;
		this.userCache = userCache;
		this.attempts = attempts;
		this.reassigner = reassigner;
		this.settings = settings;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public UserResponse me() {
		return UserResponse.from(users.findById(currentUser.id()).orElseThrow(ApiException::notFound));
	}

	@Transactional(readOnly = true)
	public List<UserResponse> list(Boolean active, Role role) {
		currentUser.requireManager();
		return users.findAll().stream()
				.filter(u -> active == null || u.isActive() == active)
				.filter(u -> role == null || u.getRole() == role)
				.sorted(byName(AppUser::getFullName).thenComparing(AppUser::getId))
				.map(UserResponse::from)
				.toList();
	}

	/** Any logged-in user. Sorted by full name with Turkish collation. */
	@Transactional(readOnly = true)
	public List<UserOption> options(boolean includeInactive) {
		currentUser.get();
		return users.findAll().stream()
				.filter(u -> includeInactive || u.isActive())
				.sorted(byName(AppUser::getFullName).thenComparing(AppUser::getId))
				.map(u -> new UserOption(u.getId(), u.getFullName(), u.isActive()))
				.toList();
	}

	@Transactional
	public UserWithTemporaryPassword create(CreateUserRequest request) {
		currentUser.requireManager();
		String email = EmailNormalizer.normalizeAndValidate(request.email());
		String fullName = validateName(request.fullName());
		if (users.existsByEmail(email)) {
			throw emailTaken();
		}
		Instant now = clock.now();
		String temporary = passwords.generateTemporaryPassword();
		AppUser user = new AppUser(email, fullName, request.role(), passwords.hash(temporary), currentUser.id(), now);
		user.setTemporaryPassword(user.getPasswordHash(), now.plus(settings.temporaryPasswordLifetime()), now);
		AppUser saved = saveAndFlush(user);
		return new UserWithTemporaryPassword(UserResponse.from(saved), temporary);
	}

	@Transactional
	public UpdateUserResponse update(UUID id, UpdateUserRequest request) {
		currentUser.requireManager();
		CurrentUser actor = currentUser.get();
		AppUser user = users.findById(id).orElseThrow(ApiException::notFound);

		boolean self = user.getId().equals(actor.id());
		boolean deactivating = Boolean.FALSE.equals(request.active()) && user.isActive();
		boolean demoting = request.role() == Role.REP && user.getRole() == Role.MANAGER;
		boolean roleChanging = request.role() != null && request.role() != user.getRole();

		// A manager cannot deactivate themselves or change their own role. This is checked before LAST_MANAGER, so
		// the only manager deactivating themselves gets CANNOT_CHANGE_SELF.
		if (self && (deactivating || roleChanging)) {
			throw ApiException.conflict("CANNOT_CHANGE_SELF",
					"Kendi hesabınızı devre dışı bırakamaz veya rolünüzü değiştiremezsiniz.");
		}
		if (user.isActive() && user.getRole() == Role.MANAGER && (deactivating || demoting)
				&& users.countByRoleAndActiveTrue(Role.MANAGER) <= 1) {
			throw ApiException.conflict("LAST_MANAGER", "Her zaman en az bir aktif yönetici bulunmalıdır.");
		}

		String email = null;
		if (request.email() != null) {
			email = EmailNormalizer.normalizeAndValidate(request.email());
			if (!email.equals(user.getEmail()) && users.existsByEmailAndIdNot(email, id)) {
				throw emailTaken();
			}
		}
		String fullName = request.fullName() == null ? null : validateName(request.fullName());

		UUID reassignTarget = deactivating ? request.reassignOpenQuotesTo() : null;
		if (reassignTarget != null) {
			boolean valid = !reassignTarget.equals(id)
					&& users.findById(reassignTarget).map(AppUser::isActive).orElse(false);
			if (!valid) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REASSIGN_TARGET",
						"Devir alacak kişi başka bir aktif kullanıcı olmalıdır.");
			}
		}

		Instant now = clock.now();
		if (email != null && !email.equals(user.getEmail())) {
			user.changeEmail(email, now);
		}
		if (fullName != null && !fullName.equals(user.getFullName())) {
			user.changeFullName(fullName, now);
		}
		if (roleChanging) {
			user.changeRole(request.role(), now);
		}
		if (request.active() != null && request.active() != user.isActive()) {
			user.changeActive(request.active(), now);
		}
		// Same transaction as the deactivation: if the reassign fails, nothing changes.
		int moved = reassignTarget == null ? 0 : reassigner.reassignOpen(id, reassignTarget, actor.id());

		AppUser saved = saveAndFlush(user);
		userCache.evict(id);
		if (deactivating) {
			// Last: the bulk update clears the persistence context.
			tokens.revokeAllActive(id, now);
		}
		return new UpdateUserResponse(UserResponse.from(saved), moved);
	}

	/** Generates a new temporary password for another user. Also lifts that user's login lockout. */
	@Transactional
	public UserWithTemporaryPassword resetPassword(UUID id) {
		currentUser.requireManager();
		AppUser user = users.findById(id).orElseThrow(ApiException::notFound);
		if (user.getId().equals(currentUser.id())) {
			throw ApiException.conflict("CANNOT_CHANGE_SELF", "Kendi hesabınız için \"şifre değiştir\" seçeneğini kullanın.");
		}
		Instant now = clock.now();
		String temporary = passwords.generateTemporaryPassword();
		user.setTemporaryPassword(passwords.hash(temporary), now.plus(settings.temporaryPasswordLifetime()), now);
		AppUser saved = saveAndFlush(user);
		userCache.evict(id);
		attempts.clearEmail(saved.getEmail());
		tokens.revokeAllActive(id, now);
		return new UserWithTemporaryPassword(UserResponse.from(saved), temporary);
	}

	@Transactional(readOnly = true)
	public OpenQuoteCountResponse openQuoteCount(UUID id) {
		currentUser.requireManager();
		users.findById(id).orElseThrow(ApiException::notFound);
		return new OpenQuoteCountResponse(reassigner.countOpen(id));
	}

	/** Sorts by Turkish collation: "Can" < "Çağlar" < "Deniz". */
	static <T> Comparator<T> byName(java.util.function.Function<T, String> name) {
		Collator collator = Collator.getInstance(Locale.forLanguageTag("tr"));
		return (a, b) -> collator.compare(name.apply(a), name.apply(b));
	}

	static String validateName(String raw) {
		String name = raw == null ? "" : raw.trim();
		if (name.length() < 2 || name.length() > 120) {
			throw ApiException.validation("fullName", "Ad soyad 2 ile 120 karakter arasında olmalıdır.");
		}
		return name;
	}

	private AppUser saveAndFlush(AppUser user) {
		try {
			return users.saveAndFlush(user);
		}
		catch (DataIntegrityViolationException e) {
			throw emailTaken(); // unique index hit by a concurrent request
		}
	}

	private static ApiException emailTaken() {
		return ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresi zaten kullanılıyor.");
	}
}
