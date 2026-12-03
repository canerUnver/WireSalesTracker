package com.wiresales.setting;

import com.wiresales.cache.CacheNames;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Redis-cached snapshot of the whole {@code setting} table (about 25 rows); evicted by {@link SettingService#update}. */
@Component
class SettingCache {

	private final SettingRepository repository;

	SettingCache(SettingRepository repository) {
		this.repository = repository;
	}

	@Cacheable(cacheNames = CacheNames.SETTINGS, key = CacheNames.ALL)
	@Transactional(readOnly = true)
	public Map<String, String> all() {
		Map<String, String> map = new LinkedHashMap<>();
		repository.findAll().forEach(s -> map.put(s.getKey(), s.getValue()));
		return map;
	}
}
