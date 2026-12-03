package com.wiresales.auth;

import com.wiresales.auth.AuthDtos.AuthResponse;
import com.wiresales.auth.AuthDtos.LoginRequest;
import com.wiresales.auth.AuthDtos.SessionUser;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.setting.AuthSettings;
import com.wiresales.user.AppUser;
import com.wiresales.user.EmailNormalizer;
import com.wiresales.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Login, refresh with rotation and reuse detection, logout, and change of the caller's own password. */
@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);
	private static final int MAX_CHAIN = 1000;

	private final UserRepository users;
	private final RefreshTokenRepository tokens;
	private final PasswordService passwords;
	private final JwtService jwt;
	private final LoginAttemptService attempts;
	private final CurrentUserCache userCache;
	private final CurrentUserProvider currentUser;
	private final AuthSettings settings;
	private final BusinessClock clock;
	private final SecureRandom random = new SecureRandom();
	/** Bcrypt hash of a throwaway value: unknown emails are checked against it so timing does not reveal them. */
	private final String dummyHash;

	public AuthService(UserRepository users, RefreshTokenRepository tokens, PasswordService passwords, JwtService jwt,
			LoginAttemptService attempts, CurrentUserCache userCache, CurrentUserProvider currentUser,
			AuthSettings settings, BusinessClock clock) {
		this.users = users;
		this.tokens = tokens;
		this.passwords = passwords;
		this.jwt = jwt;
		this.attempts = attempts;
		this.userCache = userCache;
		this.currentUser = currentUser;
		this.settings = settings;
		this.clock = clock;
		byte[] filler = new byte[24];
		random.nextBytes(filler);
		this.dummyHash = passwords.hash(Base64.getEncoder().encodeToString(filler));
	}

	@Transactional
	public AuthResponse login(LoginRequest request, String ip) {
		String email = EmailNormalizer.normalize(request.email());
		attempts.assertLoginAllowed(email, ip);

		AppUser user = users.findByEmail(email).orElse(null);
		boolean passwordOk;
		if (user == null) {
			passwords.matches(request.password(), dummyHash);
			passwordOk = false;
		}
		else {
			passwordOk = passwords.matches(request.password(), user.getPasswordHash());
		}
		if (!passwordOk) {
			attempts.recordFailure(email, ip);
			// Email, IP and time only; never the password.
			log.warn("Failed login for email={} ip={} at={}", email, ip, clock.now());
			throw invalidCredentials();
		}
		if (!user.isActive()) {
			throw accountDisabled();
		}
		Instant now = clock.now();
		if (user.getTemporaryPasswordExpiresAt() != null && now.isAfter(user.getTemporaryPasswordExpiresAt())) {
			throw ApiException.unauthorized("TEMPORARY_PASSWORD_EXPIRED",
					"Geçici şifrenizin süresi doldu. Yöneticinizden yeni bir şifre isteyin.");
		}
		attempts.clearEmail(email);
		user.markLogin(now);
		users.save(user);
		return issueSession(user, request.deviceName(), now);
	}

	/**
	 * Rotates a refresh token. No-rollback on ApiException: reuse detection revokes all sessions and must persist even
	 * though the call ends in 401.
	 */
	@Transactional(noRollbackFor = ApiException.class)
	public AuthResponse refresh(String rawToken, String ip) {
		attempts.assertRefreshAllowed(ip);
		Instant now = clock.now();
		RefreshToken token = tokens.findByTokenHash(hash(rawToken)).orElseThrow(AuthService::sessionExpired);

		RefreshToken toRotate;
		if (token.isRevoked()) {
			if (token.getReplacedById() == null) {
				throw sessionExpired(); // logged out or revoked by a password change
			}
			Instant graceEnd = token.getRevokedAt().plus(settings.refreshReuseGrace());
			if (graceEnd.isBefore(now)) {
				// Reused after the grace window: someone may have copied it. End every session of this user.
				tokens.revokeAllActive(token.getUserId(), now);
				log.warn("Refresh token reuse detected for userId={}; all sessions revoked", token.getUserId());
				throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED",
						"Oturumunuz güvenlik nedeniyle sonlandırıldı. Lütfen tekrar giriş yapın.");
			}
			toRotate = activeSuccessor(token, now);
		}
		else {
			if (token.isExpired(now)) {
				throw sessionExpired();
			}
			toRotate = token;
		}

		AppUser user = users.findById(toRotate.getUserId()).orElseThrow(AuthService::sessionExpired);
		if (!user.isActive()) {
			throw accountDisabled();
		}
		return rotate(toRotate, user, now);
	}

	/** Revokes the session of this token. Idempotent: unknown or already revoked tokens are fine. */
	@Transactional
	public void logout(String rawToken) {
		Instant now = clock.now();
		tokens.findByTokenHash(hash(rawToken)).ifPresent(token -> {
			// Also end the chain's active tip, in case the client holds an already rotated token.
			RefreshToken tip = token;
			for (int i = 0; i < MAX_CHAIN && tip != null && tip.getReplacedById() != null; i++) {
				tip = tokens.findById(tip.getReplacedById()).orElse(null);
			}
			token.revoke(now);
			if (tip != null) {
				tip.revoke(now);
			}
		});
	}

	/**
	 * Changes the caller's password. Revokes all other sessions; the session identified by {@code currentRefreshToken}
	 * (if given) stays.
	 */
	@Transactional
	public void changePassword(String currentPassword, String newPassword, String currentRefreshToken) {
		AppUser user = users.findById(currentUser.id()).orElseThrow(ApiException::notFound);
		if (!passwords.matches(currentPassword, user.getPasswordHash())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD",
					"Mevcut şifre yanlış.");
		}
		passwords.validate(newPassword, user.getEmail(), user.getFullName());
		if (passwords.matches(newPassword, user.getPasswordHash())) {
			throw PasswordService.weak("SAME_AS_CURRENT", "Yeni şifre mevcut şifrenizden farklı olmalıdır.");
		}
		Instant now = clock.now();
		user.setChosenPassword(passwords.hash(newPassword), now);
		users.saveAndFlush(user);
		userCache.evict(user.getId());
		// Revoke last: the bulk update clears the persistence context.
		if (currentRefreshToken != null && !currentRefreshToken.isBlank()) {
			tokens.revokeAllActiveExcept(user.getId(), hash(currentRefreshToken), now);
		}
		else {
			tokens.revokeAllActive(user.getId(), now);
		}
	}

	/** Daily cleanup of refresh tokens that expired or were revoked more than 30 days ago. */
	@Transactional
	public int deleteStaleTokens() {
		return tokens.deleteStale(clock.now().minus(Duration.ofDays(30)));
	}

	private RefreshToken activeSuccessor(RefreshToken start, Instant now) {
		RefreshToken tip = start;
		for (int i = 0; tip.getReplacedById() != null; i++) {
			if (i >= MAX_CHAIN) {
				throw sessionExpired();
			}
			tip = tokens.findById(tip.getReplacedById()).orElseThrow(AuthService::sessionExpired);
		}
		if (tip.isRevoked() || tip.isExpired(now)) {
			throw sessionExpired();
		}
		return tip;
	}

	private AuthResponse issueSession(AppUser user, String deviceName, Instant now) {
		String raw = newRawToken();
		tokens.save(new RefreshToken(user.getId(), hash(raw), deviceName, now,
				now.plus(settings.refreshTokenLifetime())));
		return response(user, raw, now);
	}

	private AuthResponse rotate(RefreshToken old, AppUser user, Instant now) {
		String raw = newRawToken();
		RefreshToken next = tokens.save(new RefreshToken(user.getId(), hash(raw), old.getDeviceName(), now,
				now.plus(settings.refreshTokenLifetime())));
		old.rotateTo(next, now);
		tokens.save(old);
		return response(user, raw, now);
	}

	private AuthResponse response(AppUser user, String rawRefreshToken, Instant now) {
		Duration lifetime = settings.accessTokenLifetime();
		String access = jwt.issue(user.getId(), user.getRole().name(), lifetime);
		return new AuthResponse(access, lifetime.toSeconds(), rawRefreshToken, SessionUser.from(user));
	}

	private String newRawToken() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	static String hash(String rawToken) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static ApiException invalidCredentials() {
		return ApiException.unauthorized("INVALID_CREDENTIALS", "E-posta veya şifre yanlış.");
	}

	private static ApiException accountDisabled() {
		return ApiException.unauthorized("ACCOUNT_DISABLED", "Hesabınız devre dışı. Lütfen yöneticinizle görüşün.");
	}

	private static ApiException sessionExpired() {
		return ApiException.unauthorized("SESSION_EXPIRED", "Oturumunuzun süresi doldu. Lütfen tekrar giriş yapın.");
	}
}
