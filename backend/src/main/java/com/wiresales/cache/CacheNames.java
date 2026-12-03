package com.wiresales.cache;

/** Names of the Redis reference-data caches (TTLs are configured in {@link CacheConfig}). */
public final class CacheNames {

	private CacheNames() {
	}

	/** All rows of {@code setting} as one {@code key -> value} map. */
	public static final String SETTINGS = "settings";
	/** All price bases and active price extras as one snapshot. */
	public static final String PRICE_LIST = "priceList";
	/** All country rules. */
	public static final String COUNTRY_RULES = "countryRules";
	/** All active trade measures. */
	public static final String TRADE_MEASURES = "tradeMeasures";

	/** SpEL key: every cache holds a single entry (the whole reference table is small). */
	public static final String ALL = "'all'";
}
