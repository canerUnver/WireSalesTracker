package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Unit;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class QuoteMathTest {

	private static BigDecimal bd(String s) {
		return new BigDecimal(s);
	}

	@Test
	void tonsConversionPerUnit() {
		assertThat(QuoteMath.tons(Unit.TON, bd("24.5"), null)).isEqualByComparingTo("24.5");
		assertThat(QuoteMath.tons(Unit.KG, bd("5000"), null)).isEqualByComparingTo("5.000");
		assertThat(QuoteMath.tons(Unit.ROLL, bd("400"), bd("25"))).isEqualByComparingTo("10.000");
		assertThat(QuoteMath.tons(Unit.M2, bd("1000"), bd("2.5"))).isEqualByComparingTo("2.500");
		assertThat(QuoteMath.tons(Unit.PIECE, bd("3"), bd("0.5"))).isEqualByComparingTo("0.002"); // 0.0015 HALF_UP
	}

	@Test
	void unknownWeightGivesNullTonsNeverAGuess() {
		assertThat(QuoteMath.tons(Unit.ROLL, bd("400"), null)).isNull();
		assertThat(QuoteMath.tons(Unit.PIECE, bd("1"), null)).isNull();
		assertThat(QuoteMath.tons(Unit.M2, bd("1"), null)).isNull();
		// The weight is ignored for TON and KG.
		assertThat(QuoteMath.tons(Unit.TON, bd("2"), bd("99"))).isEqualByComparingTo("2");
	}

	@Test
	void tonsAreRoundedHalfUpToThreeDecimals() {
		assertThat(QuoteMath.tons(Unit.KG, bd("1.5"), null)).isEqualByComparingTo("0.002");
		assertThat(QuoteMath.tons(Unit.KG, bd("1.4"), null)).isEqualByComparingTo("0.001");
	}

	@Test
	void valueIsRoundedHalfUpToTwoDecimals() {
		assertThat(QuoteMath.value(bd("24.5"), bd("812.35"))).isEqualByComparingTo("19902.58"); // 19902.575
		assertThat(QuoteMath.value(bd("0.333"), bd("1.00"))).isEqualByComparingTo("0.33");
	}

	@Test
	void containerEstimate() {
		assertThat(QuoteMath.containerEstimate(bd("60"), bd("25"))).isEqualByComparingTo("2.4");
		assertThat(QuoteMath.containerEstimate(BigDecimal.ZERO, bd("25"))).isEqualByComparingTo("0.0");
	}

	private Violations quantity(Unit unit, String qty, boolean allowZero) {
		Violations v = new Violations();
		QuoteMath.checkQuantity(v, "q", unit, bd(qty), allowZero);
		return v;
	}

	private Violations price(Unit unit, String price, Currency currency) {
		Violations v = new Violations();
		QuoteMath.checkUnitPrice(v, "p", unit, bd(price), currency);
		return v;
	}

	@Test
	void quantityLimitsFromTheSpecTable() {
		assertThat(quantity(Unit.TON, "10000", false).isEmpty()).isTrue();
		assertThat(quantity(Unit.TON, "10000.001", false).isEmpty()).isFalse();
		assertThat(quantity(Unit.TON, "0", false).isEmpty()).isFalse();
		assertThat(quantity(Unit.TON, "1.2345", false).isEmpty()).isFalse(); // 4 decimals
		assertThat(quantity(Unit.TON, "1.2340", false).isEmpty()).isTrue(); // trailing zero is not a decimal
		assertThat(quantity(Unit.ROLL, "400.5", false).isEmpty()).isFalse();
		assertThat(quantity(Unit.ROLL, "400", false).isEmpty()).isTrue();
		assertThat(quantity(Unit.ROLL, "1000001", false).isEmpty()).isFalse();
		assertThat(quantity(Unit.M2, "10.25", false).isEmpty()).isTrue();
		assertThat(quantity(Unit.M2, "10.255", false).isEmpty()).isFalse();
		assertThat(quantity(Unit.KG, "10000001", false).isEmpty()).isFalse();
	}

	@Test
	void zeroIsAllowedOnlyForWonQuantities() {
		assertThat(quantity(Unit.TON, "0", true).isEmpty()).isTrue();
		assertThat(quantity(Unit.TON, "-1", true).isEmpty()).isFalse();
	}

	@Test
	void priceLimitsPerUnitAndCurrency() {
		assertThat(price(Unit.KG, "150", Currency.USD).isEmpty()).isFalse();
		assertThat(price(Unit.TON, "150000", Currency.USD).isEmpty()).isFalse();
		assertThat(price(Unit.TON, "40000", Currency.TRY).isEmpty()).isTrue();
		assertThat(price(Unit.TON, "100000", Currency.EUR).isEmpty()).isTrue();
		assertThat(price(Unit.KG, "10000", Currency.TRY).isEmpty()).isTrue();
		assertThat(price(Unit.KG, "10000.01", Currency.TRY).isEmpty()).isFalse();
		assertThat(price(Unit.TON, "10.005", Currency.USD).isEmpty()).isFalse(); // 3 decimals
		assertThat(price(Unit.TON, "0", Currency.USD).isEmpty()).isFalse();
	}

	@Test
	void aDraftWithoutCurrencyDoesNotCheckTheMaximum() {
		assertThat(price(Unit.TON, "40000", null).isEmpty()).isTrue();
		assertThat(price(Unit.TON, "-5", null).isEmpty()).isFalse();
	}

	@Test
	void unitWeightLimits() {
		Violations ok = new Violations();
		QuoteMath.checkUnitWeight(ok, "w", bd("5000"));
		assertThat(ok.isEmpty()).isTrue();
		for (String bad : new String[] { "0", "5000.001", "1.2345" }) {
			Violations v = new Violations();
			QuoteMath.checkUnitWeight(v, "w", bd(bad));
			assertThat(v.isEmpty()).as(bad).isFalse();
		}
	}
}
