package com.wiresales.auth;

import com.wiresales.common.ApiException;
import com.wiresales.user.EmailNormalizer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Password rules, hashing and temporary password generation. All passwords are NFC-normalized first, so "s" with a
 * cedilla typed on different keyboards gives the same bytes. Stored as bcrypt (cost 12, see SecurityConfig).
 */
@Component
public class PasswordService {

	static final int MIN_CHARS = 10;
	static final int MAX_BYTES = 72;
	static final int TEMP_LENGTH = 12;
	/** No look-alike characters: 0/O/o, 1/l/I. */
	static final String TEMP_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";

	static final String LENGTH_MESSAGE = "En az 10 karakter kullanın; en fazla 72 bayt olabilir (yaklaşık 36–72 karakter; "
			+ "Türkçe harfler iki sayılır).";

	/** Short blocklist, compared after Locale.ROOT lowercasing. */
	private static final Set<String> BLOCKLIST = Set.of("1234567890", "12345678901", "0123456789", "password123",
			"password1234", "company123", "company1234", "company2026", "qwertyuiop", "1q2w3e4r5t", "abcdefghij",
			"iloveyou123", "welcome123");

	private final PasswordEncoder encoder;
	private final SecureRandom random = new SecureRandom();

	public PasswordService(PasswordEncoder encoder) {
		this.encoder = encoder;
	}

	public static String normalize(String password) {
		return password == null ? "" : Normalizer.normalize(password, Normalizer.Form.NFC);
	}

	/** True if the (already normalized) password fits bcrypt's 72-byte input limit. */
	public static boolean fitsBcrypt(String normalized) {
		return normalized.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
	}

	/**
	 * Checks the rules for a new password. {@code rawPassword} is normalized here. Throws 400 WEAK_PASSWORD with
	 * {@code details.reason} = LENGTH, CONTAINS_IDENTITY or TOO_COMMON.
	 */
	public void validate(String rawPassword, String email, String fullName) {
		String password = normalize(rawPassword);
		int chars = password.codePointCount(0, password.length());
		if (chars < MIN_CHARS || !fitsBcrypt(password)) {
			throw weak("LENGTH", LENGTH_MESSAGE);
		}
		String lower = password.toLowerCase(Locale.ROOT);
		String normalizedEmail = EmailNormalizer.normalize(email);
		if (lower.equals(normalizedEmail) || lower.equals(EmailNormalizer.localPart(normalizedEmail))
				|| lower.equals(normalize(fullName).trim().toLowerCase(Locale.ROOT))) {
			throw weak("CONTAINS_IDENTITY", "Şifre; e-posta adresiniz, @ işaretinden önceki kısmı veya adınız olamaz.");
		}
		if (BLOCKLIST.contains(lower)) {
			throw weak("TOO_COMMON", "Bu şifre çok yaygın. Lütfen başka bir şifre seçin.");
		}
	}

	public static ApiException weak(String reason, String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD", message, Map.of("reason", reason));
	}

	/** Hashes a password after NFC normalization. Caller must have validated the 72-byte limit. */
	public String hash(String rawPassword) {
		return encoder.encode(normalize(rawPassword));
	}

	/** Compares after NFC normalization. A password over 72 bytes can never match a stored hash. */
	public boolean matches(String rawPassword, String hash) {
		String password = normalize(rawPassword);
		return fitsBcrypt(password) && encoder.matches(password, hash);
	}

	/** Random 12-character temporary password, letters and digits, no look-alikes. */
	public String generateTemporaryPassword() {
		StringBuilder sb = new StringBuilder(TEMP_LENGTH);
		for (int i = 0; i < TEMP_LENGTH; i++) {
			sb.append(TEMP_ALPHABET.charAt(random.nextInt(TEMP_ALPHABET.length())));
		}
		return sb.toString();
	}
}
