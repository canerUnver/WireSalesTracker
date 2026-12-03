package com.wiresales.pricing;

import com.wiresales.quote.QuoteEnums.Coating;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Request and response bodies of the price list endpoints. Amounts are strings in responses. */
public final class PricingDtos {

	private PricingDtos() {
	}

	public record BaseRequest(@NotNull ProductCategory productCategory, @NotNull Currency currency,
			@NotNull BigDecimal basePricePerTon, LocalDate validFrom) {
	}

	public record BaseResponse(UUID id, ProductCategory productCategory, Currency currency, String basePricePerTon,
			LocalDate validFrom, boolean current, Instant updatedAt,
			java.util.List<com.wiresales.trade.TradeDtos.Warning> warnings) {
	}

	public record ExtraRequest(ProductCategory productCategory, @NotNull Currency currency, @NotNull PriceExtra.Type type,
			BigDecimal diameterMinMm, BigDecimal diameterMaxMm, Coating coating, Integer zincGsmMin, Integer zincGsmMax,
			BigDecimal maxTons, @NotNull BigDecimal amountPerTon, LocalDate validFrom, Boolean active) {
	}

	public record ExtraResponse(UUID id, ProductCategory productCategory, Currency currency, PriceExtra.Type type,
			String diameterMinMm, String diameterMaxMm, Coating coating, Integer zincGsmMin, Integer zincGsmMax,
			String maxTons, String amountPerTon, LocalDate validFrom, boolean active, Instant updatedAt,
			java.util.List<com.wiresales.trade.TradeDtos.Warning> warnings) {
	}
}
