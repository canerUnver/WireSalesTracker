package com.wiresales.trade;

import java.util.Set;

/** The 27 EU member states (ISO 3166-1 alpha-2). The scope token {@code EU} of a trade measure expands to these. */
public final class EuMembers {

	public static final String TOKEN = "EU";

	public static final Set<String> CODES = Set.of("AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR",
			"HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE");

	private EuMembers() {
	}

	public static boolean isMember(String countryCode) {
		return countryCode != null && CODES.contains(countryCode);
	}
}
