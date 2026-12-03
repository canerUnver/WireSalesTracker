package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Unit;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Pure money, weight and limit rules for quote lines. BigDecimal only; no double or float anywhere. */
final class QuoteMath {

	private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
	private static final BigDecimal MAX_UNIT_WEIGHT_KG = BigDecimal.valueOf(5000);

	/** Quantity and price sanity limits from the spec table ("Line limits"). */
	record Limit(BigDecimal maxQuantity, int maxQuantityDecimals, BigDecimal maxPriceForeign, BigDecimal maxPriceTry) {
	}

	private static final Map<Unit, Limit> LIMITS = Map.of(
			Unit.TON, new Limit(bd("10000"), 3, bd("100000"), bd("10000000")),
			Unit.KG, new Limit(bd("10000000"), 3, bd("100"), bd("10000")),
			Unit.ROLL, new Limit(bd("1000000"), 0, bd("10000"), bd("1000000")),
			Unit.PIECE, new Limit(bd("1000000"), 0, bd("10000"), bd("1000000")),
			Unit.M2, new Limit(bd("10000000"), 2, bd("1000"), bd("100000")));

	private QuoteMath() {
	}

	private static BigDecimal bd(String s) {
		return new BigDecimal(s);
	}

	static Limit limit(Unit unit) {
		return LIMITS.get(unit);
	}

	/**
	 * Estimated metric tons for a quantity in the given unit, rounded to 3 decimals (HALF_UP). ROLL, PIECE and M2 need
	 * {@code unitWeightKg}; without it the result is null: tons are never guessed.
	 */
	static BigDecimal tons(Unit unit, BigDecimal quantity, BigDecimal unitWeightKg) {
		return switch (unit) {
			case TON -> quantity.setScale(3, RoundingMode.HALF_UP);
			case KG -> quantity.divide(THOUSAND, 3, RoundingMode.HALF_UP);
			case ROLL, PIECE, M2 -> unitWeightKg == null ? null
					: quantity.multiply(unitWeightKg).divide(THOUSAND, 3, RoundingMode.HALF_UP);
		};
	}

	/**
	 * Price per metric ton from a price per unit: TON as is, KG x 1000, ROLL/PIECE/M2 divided by the unit weight in
	 * tons. Null when the unit weight is unknown (no guessing).
	 */
	static BigDecimal pricePerTon(Unit unit, BigDecimal unitPrice, BigDecimal unitWeightKg) {
		return switch (unit) {
			case TON -> unitPrice.setScale(2, RoundingMode.HALF_UP);
			case KG -> unitPrice.multiply(THOUSAND).setScale(2, RoundingMode.HALF_UP);
			case ROLL, PIECE, M2 -> unitWeightKg == null || unitWeightKg.signum() <= 0 ? null
					: unitPrice.multiply(THOUSAND).divide(unitWeightKg, 2, RoundingMode.HALF_UP);
		};
	}

	/** {@code quantity x unitPrice}, 2 decimals HALF_UP. */
	static BigDecimal value(BigDecimal quantity, BigDecimal unitPrice) {
		return quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
	}

	/** {@code totalTons / tonsPerContainer}, 1 decimal. Informational only. */
	static BigDecimal containerEstimate(BigDecimal totalTons, BigDecimal tonsPerContainer) {
		return totalTons.divide(tonsPerContainer, 1, RoundingMode.HALF_UP);
	}

	/** Number of decimal places ignoring trailing zeros ("10.500" has 1). */
	static int decimals(BigDecimal value) {
		return Math.max(0, value.stripTrailingZeros().scale());
	}

	/**
	 * Checks a line quantity: {@code > 0} (or {@code >= 0} for a won quantity), within the unit's maximum and decimals.
	 */
	static void checkQuantity(Violations v, String field, Unit unit, BigDecimal quantity, boolean allowZero) {
		Limit limit = limit(unit);
		if (quantity.signum() < 0 || (!allowZero && quantity.signum() == 0)) {
			v.add(field, allowZero ? "0 veya daha büyük olmalıdır." : "0'dan büyük olmalıdır.");
		}
		else if (quantity.compareTo(limit.maxQuantity()) > 0) {
			v.add(field, "En fazla " + limit.maxQuantity().toPlainString() + " " + unit + " olabilir.");
		}
		else if (decimals(quantity) > limit.maxQuantityDecimals()) {
			v.add(field, limit.maxQuantityDecimals() == 0 ? "Birim " + unit + " için tam sayı olmalıdır."
					: "Birim " + unit + " için en fazla " + limit.maxQuantityDecimals() + " ondalık basamak olabilir.");
		}
	}

	/**
	 * Checks a unit price: {@code > 0}, at most 2 decimals and, when the currency is known, below the per-unit limit.
	 * A null currency (a draft that has none yet) skips only the maximum; it is checked again on "Mark as sent".
	 */
	static void checkUnitPrice(Violations v, String field, Unit unit, BigDecimal price, Currency currency) {
		if (price.signum() <= 0) {
			v.add(field, "0'dan büyük olmalıdır.");
			return;
		}
		if (decimals(price) > 2) {
			v.add(field, "En fazla 2 ondalık basamak olabilir.");
			return;
		}
		if (currency != null) {
			BigDecimal max = currency == Currency.TRY ? limit(unit).maxPriceTry() : limit(unit).maxPriceForeign();
			if (price.compareTo(max) > 0) {
				v.add(field, "En fazla " + max.toPlainString() + " " + currency + " / " + unit + " olabilir.");
			}
		}
	}

	static void checkUnitWeight(Violations v, String field, BigDecimal weight) {
		if (weight.signum() <= 0 || weight.compareTo(MAX_UNIT_WEIGHT_KG) > 0) {
			v.add(field, "0'dan büyük ve en fazla 5000 kg olmalıdır.");
		}
		else if (decimals(weight) > 3) {
			v.add(field, "En fazla 3 ondalık basamak olabilir.");
		}
	}
}
