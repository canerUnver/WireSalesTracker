package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.AbstractIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The SQL function business_days_between must equal the old generate_series expression for every date pair. */
class BusinessDaysFunctionIntegrationTest extends AbstractIntegrationTest {

	/** All pairs over ~9 months (including pairs with finish before start and the 2024 leap-day boundary). */
	@Test
	void matchesTheGenerateSeriesExpressionForEveryPair() {
		List<Map<String, Object>> diff = jdbc.queryForList("""
				select s.d as start_date, f.d as finish_date,
				       (select count(*) from generate_series(s.d + 1, f.d, interval '1 day') g
				         where extract(isodow from g) < 6) as expected,
				       business_days_between(s.d, f.d) as actual
				from (select date '2024-01-15' + i as d from generate_series(0, 274) i) s
				cross join (select date '2024-01-15' + i as d from generate_series(0, 274) i) f
				where (select count(*) from generate_series(s.d + 1, f.d, interval '1 day') g
				        where extract(isodow from g) < 6) <> business_days_between(s.d, f.d)
				limit 10
				""");
		assertThat(diff).isEmpty();
	}

	@Test
	void nullArgumentsAndNonPositiveSpansGiveZero() {
		assertThat(jdbc.queryForObject("select business_days_between(null, date '2026-11-13')", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select business_days_between(date '2026-11-13', null)", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("select business_days_between(date '2026-11-13', date '2026-11-13')", Integer.class))
				.isZero();
		assertThat(jdbc.queryForObject("select business_days_between(date '2026-11-13', date '2026-11-02')", Integer.class))
				.isZero();
		// Friday to the next Monday: only Monday counts.
		assertThat(jdbc.queryForObject("select business_days_between(date '2026-11-13', date '2026-11-16')", Integer.class))
				.isEqualTo(1);
	}
}
