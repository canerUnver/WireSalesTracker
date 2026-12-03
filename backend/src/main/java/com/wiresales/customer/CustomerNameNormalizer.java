package com.wiresales.customer;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Computes {@code normalizedName}, the key for duplicate detection and search (spec: "Customer search and duplicate
 * check"). Always locale-independent: never uses the default locale, because in Turkish "I" lowercases to "ı".
 */
public final class CustomerNameNormalizer {

	/** Legal suffix tokens, removed from the end of the name repeatedly. Multi-token entries are written with spaces. */
	private static final List<String> LEGAL_SUFFIXES = List.of("ltd", "limited", "gmbh", "srl", "s r l", "bv", "b v",
			"sl", "s l", "sa", "a s", "as", "inc", "llc");

	/** A single letter followed by a space and another single letter: "a b c" becomes "abc". */
	private static final Pattern SINGLE_LETTERS = Pattern.compile("(?<![a-z0-9])([a-z]) (?=[a-z](?![a-z0-9]))");

	private CustomerNameNormalizer() {
	}

	/** Full normalization (steps 1 to 5). May return an empty string, e.g. for the name "Ltd.". */
	public static String normalize(String name) {
		String s = lowerAndClean(name);
		boolean removed = true;
		while (removed) {
			removed = false;
			for (String suffix : LEGAL_SUFFIXES) {
				// A preceding space is required, so a name that is only a suffix ("As") is kept.
				if (s.endsWith(" " + suffix)) {
					s = s.substring(0, s.length() - suffix.length() - 1).trim();
					removed = true;
					break;
				}
			}
		}
		return SINGLE_LETTERS.matcher(s).replaceAll("$1");
	}

	/**
	 * Key for the customer search box. Same as {@link #normalize} so "Acme GmbH" finds "acme"; falls back to the light
	 * form (steps 1 to 3) when everything would be stripped, e.g. a search for "ltd".
	 */
	public static String searchKey(String query) {
		String full = normalize(query);
		return full.isEmpty() ? lowerAndClean(query) : full;
	}

	/** Steps 1 to 3: lowercase (Locale.ROOT), map Turkish characters, dots and commas to spaces, collapse whitespace. */
	static String lowerAndClean(String name) {
		if (name == null) {
			return "";
		}
		// "İ".toLowerCase(Locale.ROOT) would leave a combining dot, so map it first.
		String s = Normalizer.normalize(name, Normalizer.Form.NFC).replace('İ', 'i').toLowerCase(Locale.ROOT);
		StringBuilder out = new StringBuilder(s.length());
		for (char c : s.toCharArray()) {
			out.append(switch (c) {
				case 'ç' -> 'c'; // ç
				case 'ğ' -> 'g'; // ğ
				case 'ı' -> 'i'; // ı
				case 'ö' -> 'o'; // ö
				case 'ş' -> 's'; // ş
				case 'ü' -> 'u'; // ü
				case '.', ',' -> ' ';
				default -> c;
			});
		}
		return out.toString().replaceAll("\\s+", " ").trim();
	}
}
