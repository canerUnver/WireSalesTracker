package com.wiresales.trade;

import com.wiresales.cache.CacheNames;
import com.wiresales.trade.TradeDtos.CountryRuleResponse;
import com.wiresales.trade.TradeDtos.TradeMeasureResponse;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Redis-cached reference data of the trade feature: every country rule and every active trade measure (each is read on
 * every quote detail). Evicted by the writes in {@link TradeService}.
 */
@Component
class TradeCache {

	private final CountryRuleRepository rules;
	private final TradeMeasureRepository measures;

	TradeCache(CountryRuleRepository rules, TradeMeasureRepository measures) {
		this.rules = rules;
		this.measures = measures;
	}

	@Cacheable(cacheNames = CacheNames.COUNTRY_RULES, key = CacheNames.ALL)
	@Transactional(readOnly = true)
	public List<CountryRuleResponse> allRules() {
		return rules.findAllByOrderByCountryCodeAsc().stream().map(TradeService::ruleResponse).toList();
	}

	/** Ordered by name, like the database query. */
	@Cacheable(cacheNames = CacheNames.TRADE_MEASURES, key = CacheNames.ALL)
	@Transactional(readOnly = true)
	public List<TradeMeasureResponse> activeMeasures() {
		return measures.findByActiveTrueOrderByNameAscIdAsc().stream().map(TradeService::measureResponse).toList();
	}
}
