package com.wiresales.pricing;

import com.wiresales.cache.CacheNames;
import com.wiresales.quote.QuoteEnums.Coating;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The whole price list (every base price, every active extra) as one immutable Redis-cached snapshot. A quote draft
 * prices every line on every render and save; with the snapshot that costs no SQL at all (it used to be two queries per
 * line). Evicted by every write in {@link PricingService}.
 */
@Component
public class PriceListCache {

	/** A base price row ({@code PriceBase}) without the audit columns. */
	public record Base(ProductCategory productCategory, Currency currency, BigDecimal basePricePerTon, LocalDate validFrom) {
	}

	/**
	 * An active extra ({@code PriceExtra}). Empty conditions match everything; a condition on a value the line lacks
	 * (a diameter range on a line without diameter) does not match.
	 */
	public record Extra(ProductCategory productCategory, Currency currency, BigDecimal diameterMinMm,
			BigDecimal diameterMaxMm, Coating coating, Integer zincGsmMin, Integer zincGsmMax, BigDecimal maxTons,
			BigDecimal amountPerTon, LocalDate validFrom) {

		boolean matches(Coating lineCoating, BigDecimal diameter, Integer zinc, BigDecimal tons) {
			if (coating != null && coating != lineCoating) {
				return false;
			}
			if ((diameterMinMm != null || diameterMaxMm != null) && diameter == null) {
				return false;
			}
			if (diameterMinMm != null && diameter.compareTo(diameterMinMm) < 0) {
				return false;
			}
			if (diameterMaxMm != null && diameter.compareTo(diameterMaxMm) > 0) {
				return false;
			}
			if ((zincGsmMin != null || zincGsmMax != null) && zinc == null) {
				return false;
			}
			if (zincGsmMin != null && zinc < zincGsmMin) {
				return false;
			}
			if (zincGsmMax != null && zinc > zincGsmMax) {
				return false;
			}
			return maxTons == null || (tons != null && tons.compareTo(maxTons) <= 0);
		}
	}

	public record PriceSnapshot(List<Base> bases, List<Extra> extras) {
	}

	private final PriceBaseRepository bases;
	private final PriceExtraRepository extras;

	PriceListCache(PriceBaseRepository bases, PriceExtraRepository extras) {
		this.bases = bases;
		this.extras = extras;
	}

	@Cacheable(cacheNames = CacheNames.PRICE_LIST, key = CacheNames.ALL)
	@Transactional(readOnly = true)
	public PriceSnapshot snapshot() {
		return new PriceSnapshot(
				bases.findAll().stream()
						.map(b -> new Base(b.productCategory, b.currency, b.basePricePerTon, b.validFrom)).toList(),
				extras.findByActiveTrue().stream()
						.map(e -> new Extra(e.productCategory, e.currency, e.diameterMinMm, e.diameterMaxMm, e.coating,
								e.zincGsmMin, e.zincGsmMax, e.maxTons, e.amountPerTon, e.validFrom))
						.toList());
	}
}
