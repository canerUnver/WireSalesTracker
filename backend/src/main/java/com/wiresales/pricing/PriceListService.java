package com.wiresales.pricing;

import com.wiresales.pricing.PriceListCache.Base;
import com.wiresales.pricing.PriceListCache.Extra;
import com.wiresales.pricing.PriceListCache.PriceSnapshot;
import com.wiresales.quote.QuoteEnums.Coating;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Computes the list price per ton of a line: the current base price plus every matching extra. Works on the cached
 * {@link PriceSnapshot} of the whole price list (no SQL per line).
 */
@Service
public class PriceListService {

	/** {@code latestValidFrom}: the newest {@code validFrom} among the base and the extras used. */
	public record ListPrice(BigDecimal listPricePerTon, LocalDate latestValidFrom) {
	}

	private final PriceListCache cache;

	public PriceListService(PriceListCache cache) {
		this.cache = cache;
	}

	/** Empty when no base price exists for the category and currency on {@code date}. */
	public Optional<ListPrice> listPrice(ProductCategory category, Currency currency, LocalDate date, BigDecimal diameterMm,
			Coating coating, Integer zincGsm, BigDecimal tons) {
		PriceSnapshot prices = cache.snapshot();
		Optional<Base> base = prices.bases().stream()
				.filter(b -> b.productCategory() == category && b.currency() == currency && !b.validFrom().isAfter(date))
				.max(Comparator.comparing(Base::validFrom));
		if (base.isEmpty()) {
			return Optional.empty();
		}
		BigDecimal sum = base.get().basePricePerTon();
		LocalDate latest = base.get().validFrom();
		for (Extra e : prices.extras()) {
			if (e.currency() == currency && !e.validFrom().isAfter(date)
					&& (e.productCategory() == null || e.productCategory() == category)
					&& e.matches(coating, diameterMm, zincGsm, tons)) {
				sum = sum.add(e.amountPerTon());
				if (e.validFrom().isAfter(latest)) {
					latest = e.validFrom();
				}
			}
		}
		return Optional.of(new ListPrice(sum, latest));
	}
}
