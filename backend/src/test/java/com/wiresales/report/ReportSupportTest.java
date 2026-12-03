package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.common.ApiException;
import com.wiresales.report.SalesReportDtos.WinRates;
import com.wiresales.report.SalesReportRepository.DecidedRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ReportSupportTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 11, 9);

	private static DecidedRow decided(long won, long lost, long expired, String denom, String num) {
		return new DecidedRow(null, null, won, lost, expired, new BigDecimal(denom), new BigDecimal(num));
	}

	@Test
	void periodDefaultsToTheCurrentMonth() {
		ReportPeriod p = ReportPeriod.parse(null, null, null, Set.of(Granularity.values()), Granularity.DAY, TODAY);
		assertThat(p.from()).isEqualTo(LocalDate.of(2026, 11, 1));
		assertThat(p.to()).isEqualTo(LocalDate.of(2026, 11, 30));
		assertThat(p.granularity()).isEqualTo(Granularity.DAY);
		assertThat(p.bucketStarts()).hasSize(30);
	}

	@Test
	void dayRangesOverAYearAreRejected() {
		LocalDate from = LocalDate.of(2025, 1, 1);
		assertThatThrownBy(() -> ReportPeriod.parse(from, TODAY, Granularity.DAY, Set.of(Granularity.DAY),
				Granularity.DAY, TODAY)).isInstanceOf(ApiException.class);
		// Exactly 366 days is allowed.
		ReportPeriod ok = ReportPeriod.parse(from.plusDays(0), from.plusDays(365), Granularity.DAY,
				Set.of(Granularity.DAY), Granularity.DAY, TODAY);
		assertThat(ok.bucketStarts()).hasSize(366);
	}

	@Test
	void weeksStartOnMondayAndMonthsAndYearsOnTheirFirstDay() {
		assertThat(Granularity.WEEK.bucketStart(LocalDate.of(2026, 11, 8))).isEqualTo(LocalDate.of(2026, 11, 2));
		assertThat(Granularity.MONTH.bucketStart(TODAY)).isEqualTo(LocalDate.of(2026, 11, 1));
		assertThat(Granularity.YEAR.bucketStart(TODAY)).isEqualTo(LocalDate.of(2026, 1, 1));
	}

	@Test
	void winRateIsNullUnderFiveDecidedQuotes() {
		WinRates few = ReportSupport.winRates(List.of(decided(2, 1, 1, "40", "20")), null);
		assertThat(few.winRate()).isNull();
		assertThat(few.tonsWinRate()).isNull();
		WinRates enough = ReportSupport.winRates(List.of(decided(3, 1, 1, "50", "20")), null);
		assertThat(enough.winRate()).isEqualTo("0.6000");
		assertThat(enough.tonsWinRate()).isEqualTo("0.4000");
	}

	@Test
	void winRateExclExpiredLeavesExpiredOutOfTheDenominator() {
		WinRates r = ReportSupport.winRates(List.of(decided(4, 1, 5, "100", "50")), null);
		assertThat(r.winRate()).isEqualTo("0.4000");
		assertThat(r.winRateExclExpired()).isEqualTo("0.8000");
	}

	@Test
	void tonsWinRateIsCappedAtOneButTheRawValueIsKept() {
		WinRates r = ReportSupport.winRates(List.of(decided(5, 0, 0, "40", "50")), null);
		assertThat(r.tonsWinRateRaw()).isEqualTo("1.2500");
		assertThat(r.tonsWinRate()).isEqualTo("1.0000");
	}
}
