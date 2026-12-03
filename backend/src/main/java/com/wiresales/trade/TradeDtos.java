package com.wiresales.trade;

import com.wiresales.quote.QuoteEnums.ProductCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Request and response bodies of the country rule and trade measure endpoints. */
public final class TradeDtos {

	private TradeDtos() {
	}

	/** {@code version} is optional; when sent and stale the update returns 409. */
	public record CountryRuleRequest(@Size(max = 50, message = "En fazla 50 belge olabilir.") List<@Size(max = 200) String> requiredDocuments,
			@Size(max = 4000) String notes, Integer version) {
	}

	public record CountryRuleResponse(String countryCode, List<String> requiredDocuments, String notes, Instant updatedAt,
			int version) {
	}

	/** {@code scopeCountries}: 2-letter codes or the token EU (the 27 member states). Empty categories = all. */
	public record TradeMeasureRequest(@NotBlank @Size(max = 200) String name, @NotNull TradeMeasure.Type type,
			@NotEmpty @Size(max = 100, message = "En fazla 100 ülke olabilir.") List<String> scopeCountries, List<ProductCategory> productCategories,
			@Size(max = 500) String cnCodes, @NotNull TradeMeasure.Status status, LocalDate expectedDate,
			@Size(max = 200) String dutyRate, @Size(max = 500) String sourceUrl, @Size(max = 1000) String note,
			Boolean active) {
	}

	/**
	 * Also the immutable, Redis-cached form of an active measure used for matching (see {@link TradeCache}); the
	 * matching methods are not part of the JSON.
	 */
	public record TradeMeasureResponse(UUID id, String name, TradeMeasure.Type type, List<String> scopeCountries,
			List<ProductCategory> productCategories, String cnCodes, TradeMeasure.Status status, LocalDate expectedDate,
			String dutyRate, String sourceUrl, String note, boolean active, Instant updatedAt, List<Warning> warnings) {

		/** The scope with EU expanded to the 27 member states. */
		public Set<String> expandedCountries() {
			return scopeCountries.stream()
					.flatMap(c -> EuMembers.TOKEN.equals(c) ? EuMembers.CODES.stream() : Stream.of(c))
					.collect(Collectors.toSet());
		}

		public boolean coversCountry(String countryCode) {
			return countryCode != null && expandedCountries().contains(countryCode);
		}

		/** True when the category list is empty (all categories) or contains the category. */
		public boolean coversCategory(ProductCategory category) {
			return productCategories.isEmpty() || productCategories.contains(category);
		}
	}

	/** {@code code}: TRADE_MEASURE or MELT_COUNTRY_MISSING. Warnings never block an action. */
	public record Warning(String code, String message, UUID tradeMeasureId) {
	}
}
