package com.wiresales.user;

import com.wiresales.auth.CurrentUserCache;
import com.wiresales.auth.LoginAttemptService;
import com.wiresales.auth.PasswordService;
import com.wiresales.auth.RefreshTokenRepository;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.setting.AuthSettings;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Startup-only account operations: first-manager bootstrap, the manager recovery command and the dev seed users.
 * None of these is reachable through the API, and none runs without being configured or requested.
 */
@Service
public class UserBootstrapService {

	private static final Logger log = LoggerFactory.getLogger(UserBootstrapService.class);

	private final UserRepository users;
	private final RefreshTokenRepository tokens;
	private final PasswordService passwords;
	private final CurrentUserCache userCache;
	private final LoginAttemptService attempts;
	private final AuthSettings settings;
	private final BusinessClock clock;

	public UserBootstrapService(UserRepository users, RefreshTokenRepository tokens, PasswordService passwords,
			CurrentUserCache userCache, LoginAttemptService attempts, AuthSettings settings, BusinessClock clock) {
		this.users = users;
		this.tokens = tokens;
		this.passwords = passwords;
		this.userCache = userCache;
		this.attempts = attempts;
		this.settings = settings;
		this.clock = clock;
	}

	/**
	 * Creates the first MANAGER only if the user table has zero rows. With any existing row the settings are ignored.
	 * Missing settings only log a warning; a bootstrap password that breaks the password rules fails startup.
	 *
	 * @return true if a manager was created
	 */
	@Transactional
	public boolean bootstrapIfEmpty(String email, String fullName, String password) {
		if (users.count() > 0) {
			return false;
		}
		if (isBlank(email) || isBlank(fullName) || isBlank(password)) {
			log.warn("No users and no bootstrap admin configured. Set APP_BOOTSTRAP_EMAIL, APP_BOOTSTRAP_NAME "
					+ "and APP_BOOTSTRAP_PASSWORD to create the first manager.");
			return false;
		}
		String normalizedEmail;
		String name;
		try {
			normalizedEmail = EmailNormalizer.normalizeAndValidate(email);
			name = UserService.validateName(fullName);
			passwords.validate(password, normalizedEmail, name);
		}
		catch (ApiException e) {
			throw new IllegalStateException("Invalid bootstrap manager configuration: " + e.getMessage()
					+ (e.details().isEmpty() ? "" : " " + e.details()), e);
		}
		Instant now = clock.now();
		AppUser manager = new AppUser(normalizedEmail, name, Role.MANAGER, passwords.hash(password), null, now);
		manager.setBootstrapPassword(manager.getPasswordHash(), now);
		users.save(manager);
		log.info("Created the first manager {}", normalizedEmail);
		return true;
	}

	/**
	 * Recovery command: makes the user an active MANAGER with a new temporary password, revokes all their sessions and
	 * clears the lockout.
	 *
	 * @return the temporary password, or empty if the email does not exist (nothing is changed)
	 */
	@Transactional
	public Optional<String> recoverManager(String email) {
		Optional<AppUser> found = users.findByEmail(EmailNormalizer.normalize(email));
		if (found.isEmpty()) {
			return Optional.empty();
		}
		AppUser user = found.get();
		Instant now = clock.now();
		String temporary = passwords.generateTemporaryPassword();
		if (user.getRole() != Role.MANAGER) {
			user.changeRole(Role.MANAGER, now);
		}
		user.changeActive(true, now);
		user.setTemporaryPassword(passwords.hash(temporary), now.plus(settings.temporaryPasswordLifetime()), now);
		users.saveAndFlush(user);
		userCache.evict(user.getId());
		attempts.clearEmail(user.getEmail());
		tokens.revokeAllActive(user.getId(), now);
		return Optional.of(temporary);
	}

	/** Dev profile only: creates the seed users that do not exist yet. Returns email to random password. */
	@Transactional
	public Map<String, String> seedDevUsers() {
		Map<String, String> created = new LinkedHashMap<>();
		Instant now = clock.now();
		Object[][] seeds = { { "manager@example.test", "Deneme Yönetici", Role.MANAGER },
				{ "rep1@example.test", "Deneme Temsilci Bir", Role.REP }, { "rep2@example.test", "Deneme Temsilci İki", Role.REP } };
		for (Object[] seed : seeds) {
			String email = (String) seed[0];
			if (users.existsByEmail(email)) {
				continue;
			}
			String password = passwords.generateTemporaryPassword();
			AppUser user = new AppUser(email, (String) seed[1], (Role) seed[2], passwords.hash(password), null, now);
			user.setSeedPassword(user.getPasswordHash(), now);
			users.save(user);
			created.put(email, password);
		}
		return created;
	}

	private static boolean isBlank(String s) {
		return s == null || s.isBlank();
	}
}
