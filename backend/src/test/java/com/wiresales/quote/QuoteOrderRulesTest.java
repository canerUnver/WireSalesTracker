package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.quote.QuoteEnums.BalanceMethod;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class QuoteOrderRulesTest {

	private static final LocalDate PI = LocalDate.of(2026, 11, 3);
	private static final LocalDate ADVANCE = LocalDate.of(2026, 11, 5);
	private static final LocalDate LC = LocalDate.of(2026, 11, 8);

	@Test
	void advanceAndLcBothRequiredGivesTheLatestDate() {
		assertThat(QuoteOrderRules.confirmedAt(30, BalanceMethod.LC_AT_SIGHT, PI, ADVANCE, LC)).isEqualTo(LC);
		assertThat(QuoteOrderRules.confirmedAt(30, BalanceMethod.LC_DEFERRED, PI, LC, ADVANCE)).isEqualTo(LC);
		assertThat(QuoteOrderRules.confirmedAt(30, BalanceMethod.LC_AT_SIGHT, PI, ADVANCE, null)).isNull();
		assertThat(QuoteOrderRules.confirmedAt(30, BalanceMethod.LC_AT_SIGHT, PI, null, LC)).isNull();
	}

	@Test
	void onlyTheRequiredDatesCount() {
		assertThat(QuoteOrderRules.confirmedAt(100, null, PI, ADVANCE, null)).isEqualTo(ADVANCE);
		assertThat(QuoteOrderRules.confirmedAt(30, BalanceMethod.CAD_DP, PI, ADVANCE, LC)).isEqualTo(ADVANCE);
		assertThat(QuoteOrderRules.confirmedAt(0, BalanceMethod.LC_AT_SIGHT, PI, ADVANCE, LC)).isEqualTo(LC);
		assertThat(QuoteOrderRules.confirmedAt(30, BalanceMethod.DA, PI, null, LC)).isNull();
	}

	@Test
	void nothingRequiredConfirmsOnThePiDate() {
		assertThat(QuoteOrderRules.confirmedAt(0, BalanceMethod.OPEN_ACCOUNT_INSURED, PI, null, null)).isEqualTo(PI);
		assertThat(QuoteOrderRules.confirmedAt(0, BalanceMethod.DA, null, null, null)).isNull();
		assertThat(QuoteOrderRules.confirmedAt(null, null, PI, null, null)).isEqualTo(PI);
	}

	@Test
	void missingListsTheProformaTheAdvanceAndTheLcInThatOrder() {
		assertThat(QuoteOrderRules.missing(null, 30, BalanceMethod.LC_AT_SIGHT, null, null))
				.containsExactly("PROFORMA", "ADVANCE", "LC");
		assertThat(QuoteOrderRules.missing(PI, 30, BalanceMethod.LC_AT_SIGHT, ADVANCE, null)).containsExactly("LC");
		assertThat(QuoteOrderRules.missing(PI, 30, BalanceMethod.CAD_DP, null, null)).containsExactly("ADVANCE");
		assertThat(QuoteOrderRules.missing(null, 0, BalanceMethod.DA, null, null)).containsExactly("PROFORMA");
		assertThat(QuoteOrderRules.missing(PI, 100, null, ADVANCE, null)).isEmpty();
	}

	@Test
	void autoCloseDueDateUsesTheLatestClockStartAndNeverPrecedesTheStartDate() {
		LocalDate won = LocalDate.of(2026, 9, 1);
		LocalDate start = LocalDate.of(2000, 1, 1);
		assertThat(QuoteOrderRules.autoCloseOn(won, null, null, null, null, 60, start)).isEqualTo(won.plusDays(60));
		LocalDate pi = LocalDate.of(2026, 10, 10);
		assertThat(QuoteOrderRules.autoCloseOn(won, pi, null, null, null, 60, start)).isEqualTo(pi.plusDays(60));
		LocalDate restored = LocalDate.of(2026, 11, 1);
		assertThat(QuoteOrderRules.autoCloseOn(won, pi, restored, null, null, 60, start)).isEqualTo(restored.plusDays(60));
		LocalDate grace = LocalDate.of(2027, 3, 1);
		assertThat(QuoteOrderRules.autoCloseOn(won, null, null, null, null, 60, grace)).isEqualTo(grace);
		assertThat(QuoteOrderRules.autoCloseOn(won, null, null, pi, null, 60, start)).isNull();
		assertThat(QuoteOrderRules.autoCloseOn(won, null, null, null, pi, 60, start)).isNull();
	}

	@Test
	void closingSoonIsZeroToSevenDaysBefore() {
		LocalDate today = LocalDate.of(2026, 11, 9);
		assertThat(QuoteOrderRules.closingSoon(today, today)).isTrue();
		assertThat(QuoteOrderRules.closingSoon(today.plusDays(7), today)).isTrue();
		assertThat(QuoteOrderRules.closingSoon(today.plusDays(8), today)).isFalse();
		assertThat(QuoteOrderRules.closingSoon(today.minusDays(1), today)).isFalse();
		assertThat(QuoteOrderRules.closingSoon(null, today)).isFalse();
	}
}
