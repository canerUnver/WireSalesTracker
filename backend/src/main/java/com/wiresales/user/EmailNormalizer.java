package com.wiresales.user;

import com.wiresales.common.ApiException;
import java.util.Locale;

/**
 * Email rules. Normalization is always trim + {@code toLowerCase(Locale.ROOT)}: the default or Turkish locale would
 * turn "I" into the dotless "i" and break lookups. Valid emails are ASCII only (0x21-0x7E).
 */
public final class EmailNormalizer {

	public static final int MAX_LENGTH = 200;

	private EmailNormalizer() {
	}

	/** Normalizes for login and lookups. Does not validate; null becomes the empty string. */
	public static String normalize(String email) {
		return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
	}

	/** Normalizes and validates an email that is going to be stored. Throws 400 VALIDATION_ERROR. */
	public static String normalizeAndValidate(String email) {
		String trimmed = email == null ? "" : email.trim();
		if (trimmed.isEmpty() || trimmed.length() > MAX_LENGTH) {
			throw ApiException.validation("email", "E-posta zorunludur ve en fazla 200 karakter olabilir.");
		}
		for (int i = 0; i < trimmed.length(); i++) {
			char c = trimmed.charAt(i);
			if (c < 0x21 || c > 0x7E) {
				throw ApiException.validation("email", "E-posta yalnızca ASCII karakterler içermelidir.");
			}
		}
		int at = trimmed.indexOf('@');
		if (at <= 0 || at != trimmed.lastIndexOf('@') || at == trimmed.length() - 1) {
			throw ApiException.validation("email", "E-posta, iki yanında metin olan tek bir @ işareti içermelidir.");
		}
		return trimmed.toLowerCase(Locale.ROOT);
	}

	/** Part before the @ of a normalized email. */
	public static String localPart(String normalizedEmail) {
		int at = normalizedEmail.indexOf('@');
		return at < 0 ? normalizedEmail : normalizedEmail.substring(0, at);
	}
}
