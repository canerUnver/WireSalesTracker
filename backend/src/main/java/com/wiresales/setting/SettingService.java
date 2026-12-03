package com.wiresales.setting;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.cache.CacheNames;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingService {

	/** Allowed integer range (min, max) per known key. Ranges for the last four keys are an assumption (spec gives none). */
	private static final Map<String, int[]> RANGES = Map.ofEntries(
			Map.entry("auth.accessTokenMinutes", new int[] { 5, 60 }),
			Map.entry("auth.refreshReuseGraceSeconds", new int[] { 0, 300 }),
			Map.entry("auth.temporaryPasswordHours", new int[] { 1, 168 }),
			Map.entry("auth.refreshTokenDays", new int[] { 1, 90 }),
			Map.entry("auth.loginMaxFailuresPerEmail", new int[] { 1, 100 }),
			Map.entry("auth.loginMaxFailuresPerIp", new int[] { 1, 1000 }),
			Map.entry("auth.loginLockMinutes", new int[] { 1, 1440 }),
			Map.entry("auth.refreshMaxPerMinutePerIp", new int[] { 1, 1000 }),
			Map.entry("quote.defaultValidityDays", new int[] { 1, 30 }),
			Map.entry("quote.followUpBusinessDays", new int[] { 1, 10 }),
			Map.entry("quote.maxBackdateDays", new int[] { 1, 21 }),
			Map.entry("followUp.oldOverdueDays", new int[] { 1, 365 }),
			Map.entry("order.confirmationAlertDays", new int[] { 1, 365 }),
			Map.entry("order.autoCloseDays", new int[] { 30, 365 }),
			Map.entry("reorder.dormantDays", new int[] { 1, 730 }));

	private final SettingRepository repository;
	private final SettingCache cache;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public SettingService(SettingRepository repository, SettingCache cache, CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.cache = cache;
		this.repository = repository;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	/**
	 * Reads an integer setting; falls back to {@code defaultValue} if the row is missing or not a number. The reads
	 * below come from the Redis-cached snapshot of the setting table (see {@link SettingCache}).
	 */
	public int getInt(String key, int defaultValue) {
		return Optional.ofNullable(cache.all().get(key)).map(v -> {
			try {
				return Integer.parseInt(v.trim());
			} catch (NumberFormatException e) {
				return defaultValue;
			}
		}).orElse(defaultValue);
	}

	/** Reads a decimal setting; falls back to {@code defaultValue} if the row is missing or not a number. */
	public BigDecimal getDecimal(String key, BigDecimal defaultValue) {
		return Optional.ofNullable(cache.all().get(key)).map(v -> {
			try {
				return new BigDecimal(v.trim());
			} catch (NumberFormatException e) {
				return defaultValue;
			}
		}).orElse(defaultValue);
	}

	public Optional<String> getString(String key) {
		return Optional.ofNullable(cache.all().get(key));
	}

	/** All settings whose key starts with the prefix, as {@code key without prefix -> value}. */
	public Map<String, String> getByPrefix(String prefix) {
		Map<String, String> result = new TreeMap<>();
		cache.all().forEach((k, v) -> {
			if (k.startsWith(prefix)) {
				result.put(k.substring(prefix.length()), v);
			}
		});
		return result;
	}

	@Transactional(readOnly = true)
	public List<SettingResponse> list() {
		return repository.findAll().stream().map(SettingResponse::from)
				.sorted((a, b) -> a.key().compareTo(b.key())).toList();
	}

	/** Evicts the cached snapshot after the transaction commits (a rolled-back update leaves the cache untouched). */
	@Transactional
	@CacheEvict(cacheNames = CacheNames.SETTINGS, key = CacheNames.ALL)
	public SettingResponse update(String key, String value) {
		currentUser.requireManager();
		Setting setting = repository.findById(key).orElseThrow(ApiException::notFound);
		int[] range = RANGES.get(key);
		String trimmed = value == null ? "" : value.trim();
		if (range != null) {
			int parsed;
			try {
				parsed = Integer.parseInt(trimmed);
			} catch (NumberFormatException e) {
				throw ApiException.validation("value", "Tam sayı olmalıdır.");
			}
			if (parsed < range[0] || parsed > range[1]) {
				throw ApiException.validation("value", range[0] + " ile " + range[1] + " arasında olmalıdır.");
			}
			trimmed = Integer.toString(parsed);
		} else if ("quote.tonsPerContainer".equals(key)) {
			BigDecimal parsed;
			try {
				parsed = new BigDecimal(trimmed);
			} catch (NumberFormatException e) {
				throw ApiException.validation("value", "Sayı olmalıdır.");
			}
			if (parsed.signum() <= 0 || parsed.compareTo(BigDecimal.valueOf(1000)) > 0) {
				throw ApiException.validation("value", "0'dan büyük ve en fazla 1000 olmalıdır.");
			}
			trimmed = parsed.toPlainString();
		} else if ("pricing.repMaxDiscountPct".equals(key) || "pricing.spreadFlagPct".equals(key)) {
			BigDecimal parsed;
			try {
				parsed = new BigDecimal(trimmed);
			} catch (NumberFormatException e) {
				throw ApiException.validation("value", "Sayı olmalıdır.");
			}
			if (parsed.signum() < 0 || parsed.compareTo(BigDecimal.valueOf(100)) > 0) {
				throw ApiException.validation("value", "0 ile 100 arasında olmalıdır.");
			}
			trimmed = parsed.toPlainString();
		} else if (key.startsWith("quote.defaultPlace.") && (trimmed.isEmpty() || trimmed.length() > 100)) {
			throw ApiException.validation("value", "1 ile 100 karakter arasında olmalıdır.");
		} else if (trimmed.isEmpty() || trimmed.length() > 500) {
			throw ApiException.validation("value", "1 ile 500 karakter arasında olmalıdır.");
		}
		if ("order.autoCloseDays".equals(key)) {
			int min = getInt("order.confirmationAlertDays", 14) + 7;
			if (Integer.parseInt(trimmed) <= min) {
				throw ApiException.validation("value", "Onay uyarı gününden en az 8 gün fazla olmalıdır (en az " + (min + 1) + ").");
			}
		}
		if ("order.autoCloseStartDate".equals(key)) {
			try {
				trimmed = java.time.LocalDate.parse(trimmed).toString();
			} catch (java.time.format.DateTimeParseException e) {
				throw ApiException.validation("value", "yyyy-MM-dd biçiminde bir tarih olmalıdır.");
			}
		}
		setting.change(trimmed, clock.now(), currentUser.actorIdOrNull());
		return SettingResponse.from(repository.save(setting));
	}
}
