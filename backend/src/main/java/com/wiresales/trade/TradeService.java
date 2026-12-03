package com.wiresales.trade;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.cache.CacheNames;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.trade.TradeDtos.CountryRuleRequest;
import com.wiresales.trade.TradeDtos.CountryRuleResponse;
import com.wiresales.trade.TradeDtos.TradeMeasureRequest;
import com.wiresales.trade.TradeDtos.TradeMeasureResponse;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Country rules and trade measures: manager edits, everyone reads. Also the matching used by quote details. */
@Service
public class TradeService {

	private static final Pattern COUNTRY = Pattern.compile("[A-Za-z]{2}");

	private final TradeCache cache;
	private final CountryRuleRepository rules;
	private final TradeMeasureRepository measures;
	private final CurrentUserProvider currentUser;
	private final BusinessClock clock;

	public TradeService(CountryRuleRepository rules, TradeMeasureRepository measures, TradeCache cache,
			CurrentUserProvider currentUser,
			BusinessClock clock) {
		this.cache = cache;
		this.rules = rules;
		this.measures = measures;
		this.currentUser = currentUser;
		this.clock = clock;
	}

	// ------------------------------------------------------------------ country rules

	@Transactional(readOnly = true)
	public List<CountryRuleResponse> listRules() {
		return rules.findAllByOrderByCountryCodeAsc().stream().map(TradeService::ruleResponse).toList();
	}

	/** A country without a rule returns an empty rule (version 0) instead of 404, so the app can show an edit form. */
	@Transactional(readOnly = true)
	public CountryRuleResponse getRule(String code) {
		String c = country("code", code);
		return rules.findById(c).map(TradeService::ruleResponse)
				.orElse(new CountryRuleResponse(c, List.of(), null, null, 0));
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.COUNTRY_RULES, key = CacheNames.ALL)
	public CountryRuleResponse saveRule(String code, CountryRuleRequest r) {
		currentUser.requireManager();
		String c = country("code", code);
		CountryRule rule = rules.findById(c).orElseGet(() -> new CountryRule(c));
		if (r.version() != null && rule.updatedAt != null && r.version() != rule.version) {
			throw ApiException.conflict("CONFLICT", "Kural başka biri tarafından değiştirildi. Sayfayı yenileyip tekrar deneyin.");
		}
		List<String> docs = r.requiredDocuments() == null ? List.of()
				: r.requiredDocuments().stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
		rule.requiredDocuments = docs.isEmpty() ? null : String.join("\n", docs);
		rule.notes = r.notes() == null || r.notes().isBlank() ? null : r.notes().trim();
		rule.updatedAt = clock.now();
		rule.updatedBy = currentUser.actorIdOrNull();
		return ruleResponse(rules.saveAndFlush(rule));
	}

	/** The rule of a country, for quote details (from the Redis-cached rules). */
	public Optional<CountryRuleResponse> ruleFor(String countryCode) {
		return countryCode == null ? Optional.empty()
				: cache.allRules().stream().filter(r -> countryCode.equals(r.countryCode())).findFirst();
	}

	// ----------------------------------------------------------------- trade measures

	@Transactional(readOnly = true)
	public List<TradeMeasureResponse> listMeasures(Boolean active) {
		List<TradeMeasure> list = Boolean.TRUE.equals(active) ? measures.findByActiveTrueOrderByNameAscIdAsc()
				: measures.findAllByOrderByNameAscIdAsc();
		return list.stream().filter(m -> active == null || m.active == active).map(m -> withWarnings(measureResponse(m))).toList();
	}

	@Transactional(readOnly = true)
	public TradeMeasureResponse getMeasure(UUID id) {
		return withWarnings(measureResponse(measures.findById(id).orElseThrow(ApiException::notFound)));
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.TRADE_MEASURES, key = CacheNames.ALL)
	public TradeMeasureResponse createMeasure(TradeMeasureRequest r) {
		currentUser.requireManager();
		TradeMeasure m = new TradeMeasure(clock.now());
		apply(m, r);
		return withWarnings(measureResponse(measures.saveAndFlush(m)));
	}

	@Transactional
	@CacheEvict(cacheNames = CacheNames.TRADE_MEASURES, key = CacheNames.ALL)
	public TradeMeasureResponse updateMeasure(UUID id, TradeMeasureRequest r) {
		currentUser.requireManager();
		TradeMeasure m = measures.findById(id).orElseThrow(ApiException::notFound);
		apply(m, r);
		m.updatedAt = clock.now();
		return withWarnings(measureResponse(measures.saveAndFlush(m)));
	}

	/** Quotes that point at the measure as a loss reason keep working: the link is cleared by the database. */
	@Transactional
	@CacheEvict(cacheNames = CacheNames.TRADE_MEASURES, key = CacheNames.ALL)
	public void deleteMeasure(UUID id) {
		currentUser.requireManager();
		measures.delete(measures.findById(id).orElseThrow(ApiException::notFound));
	}

	private void apply(TradeMeasure m, TradeMeasureRequest r) {
		m.name = r.name().trim();
		m.type = r.type();
		m.scopeCountries = TradeMeasure.join(r.scopeCountries().stream().map(TradeService::scopeToken).distinct().toList());
		m.productCategories = TradeMeasure.join(r.productCategories() == null ? null
				: r.productCategories().stream().map(ProductCategory::name).distinct().toList());
		m.cnCodes = blankToNull(r.cnCodes());
		m.status = r.status();
		m.expectedDate = r.expectedDate();
		m.dutyRate = blankToNull(r.dutyRate());
		m.sourceUrl = blankToNull(r.sourceUrl());
		m.note = blankToNull(r.note());
		if (r.active() != null) {
			m.active = r.active();
		}
	}

	// ---------------------------------------------------------- matching (quote details, R41)

	/** Active measures ordered by name (Redis-cached). */
	public List<TradeMeasureResponse> activeMeasures() {
		return cache.activeMeasures();
	}

	/** Active measures covering the country and at least one of the categories. */
	public List<TradeMeasureResponse> matching(String countryCode, Collection<ProductCategory> categories) {
		return activeMeasures().stream()
				.filter(m -> m.coversCountry(countryCode) && categories.stream().anyMatch(m::coversCategory)).toList();
	}

	@Transactional(readOnly = true)
	public boolean measureExists(UUID id) {
		return measures.existsById(id);
	}

	/**
	 * D30: a measure that is still waiting for a step (investigation, registration, provisional) whose expected date has
	 * passed gets TRADE_DATE_PASSED. Added to API responses only; the Redis-cached copy has no warnings (they depend on
	 * the day).
	 */
	private TradeMeasureResponse withWarnings(TradeMeasureResponse r) {
		boolean waiting = r.status() == TradeMeasure.Status.INVESTIGATION || r.status() == TradeMeasure.Status.REGISTRATION
				|| r.status() == TradeMeasure.Status.PROVISIONAL;
		if (!waiting || r.expectedDate() == null || !r.expectedDate().isBefore(clock.today())) {
			return r;
		}
		return new TradeMeasureResponse(r.id(), r.name(), r.type(), r.scopeCountries(), r.productCategories(), r.cnCodes(),
				r.status(), r.expectedDate(), r.dutyRate(), r.sourceUrl(), r.note(), r.active(), r.updatedAt(),
				List.of(new TradeDtos.Warning("TRADE_DATE_PASSED",
						"Beklenen tarih geçmiş; önlemin durumunu güncelleyin.", null)));
	}

	public static TradeMeasureResponse measureResponse(TradeMeasure m) {
		return new TradeMeasureResponse(m.id, m.name, m.type, m.scopeList(), m.categoryList(), m.cnCodes, m.status,
				m.expectedDate, m.dutyRate, m.sourceUrl, m.note, m.active, m.updatedAt, List.of());
	}

	static CountryRuleResponse ruleResponse(CountryRule r) {
		List<String> docs = r.requiredDocuments == null ? List.of() : Arrays.asList(r.requiredDocuments.split("\n"));
		return new CountryRuleResponse(r.countryCode, docs, r.notes, r.updatedAt, r.version);
	}

	// ------------------------------------------------------------------------ helpers

	private static String country(String field, String code) {
		if (code == null || !COUNTRY.matcher(code).matches()) {
			throw ApiException.validation(field, "İki harfli ülke kodu olmalıdır.");
		}
		return code.toUpperCase(Locale.ROOT);
	}

	private static String scopeToken(String token) {
		String t = token == null ? "" : token.trim().toUpperCase(Locale.ROOT);
		if (!COUNTRY.matcher(t).matches()) {
			throw ApiException.validation("scopeCountries", "Her kayıt iki harfli ülke kodu veya EU olmalıdır.");
		}
		return t;
	}

	private static String blankToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
