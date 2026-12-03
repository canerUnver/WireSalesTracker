package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * BE-15 monthly tons and BE-16 quoted outcome (docs/features/web-redesign.md section 7). Today is 2026-11-09.
 *
 * <pre>
 * rep1: A 10 t sent 10-05, won in full 10-20 | B 10 t sent 10-10, partial win 6 t on 11-03
 *       C 8 t sent 10-12, lost 11-02 | D 5 t sent 11-02, still open
 *       E 4 t sent 09-20, lost 10-02 and re-quoted by E2 (4 t, sent 11-01, won 11-05)
 * rep2: F 20 t sent 10-15, won in full 11-04 | G 7 t sent 10-15 (SENT), expired 11-06
 * </pre>
 */
class ChartReportsIntegrationTest extends AbstractReportIntegrationTest {

	private static final String RANGE = "from=2026-10-01&to=2026-11-30";

	@BeforeEach
	void fixture() throws Exception {
		String de = customer(rep1Token, "German Buyer", "DE");
		String fr = customer(rep1Token, "French Buyer", "FR");
		String frRep2 = customer(rep2Token, "Another French Buyer", "FR");

		String a = sent(rep1Token, de, "USD", "10", "900", LocalDate.of(2026, 10, 5));
		won(rep1Token, a, LocalDate.of(2026, 10, 20), null);
		String b = sent(rep1Token, fr, "USD", "10", "900", LocalDate.of(2026, 10, 10));
		won(rep1Token, b, LocalDate.of(2026, 11, 3), "6");
		String c = sent(rep1Token, de, "USD", "8", "900", LocalDate.of(2026, 10, 12));
		lost(rep1Token, c, "PRICE", LocalDate.of(2026, 11, 2));
		sent(rep1Token, de, "USD", "5", "900", LocalDate.of(2026, 11, 2));
		String e = sent(rep1Token, de, "EUR", "4", "800", LocalDate.of(2026, 9, 20));
		lost(rep1Token, e, "PRICE", LocalDate.of(2026, 10, 2));
		// E2: a duplicate of E that was sent and won; the chain counts once, at E2.
		String e2 = api(201, "POST", "/api/quotes/" + e + "/duplicate", null, rep1Token).get("id").asString();
		send(rep1Token, e2, java.util.Map.of());
		jdbc.update("update quote set sent_at = ? where id = ?::uuid", LocalDate.of(2026, 11, 1), e2);
		won(rep1Token, e2, LocalDate.of(2026, 11, 5), null);

		String f = sent(rep2Token, frRep2, "USD", "20", "900", LocalDate.of(2026, 10, 15));
		won(rep2Token, f, LocalDate.of(2026, 11, 4), null);
		String g = sent(rep2Token, frRep2, "USD", "7", "900", LocalDate.of(2026, 10, 15));
		expire(g, LocalDate.of(2026, 11, 6));
	}

	private static BigDecimal d(JsonNode n) {
		return new BigDecimal(n.asString());
	}

	// ----------------------------------------------------------------------------------- BE-15

	@Test
	void monthlyTonsHasEveryMonthWithWonByWonAtAndMissedByMissedAt() throws Exception {
		JsonNode r = report("monthly-tons", RANGE, managerToken);
		assertThat(r.get("period").get("from").asString()).isEqualTo("2026-10-01");
		JsonNode months = r.get("months");
		assertThat(months).hasSize(2);
		JsonNode oct = months.get(0);
		JsonNode nov = months.get(1);
		assertThat(oct.get("month").asString()).isEqualTo("2026-10-01");
		assertThat(nov.get("month").asString()).isEqualTo("2026-11-01");
		assertThat(d(oct.get("won").get("tons"))).isEqualByComparingTo("10"); // A
		assertThat(d(oct.get("missed").get("tons"))).isEqualByComparingTo("0"); // E is re-quoted: left out
		assertThat(d(nov.get("won").get("tons"))).isEqualByComparingTo("30"); // B 6 + E2 4 + F 20
		assertThat(d(nov.get("missed").get("tons"))).isEqualByComparingTo("15"); // C 8 + G 7
		assertThat(nov.get("won").get("incomplete").asInt()).isZero();

		// A longer range lists the empty months with zero tons.
		JsonNode wide = report("monthly-tons", "from=2026-08-15&to=2026-12-02", managerToken).get("months");
		assertThat(wide).hasSize(5);
		assertThat(wide.get(0).get("month").asString()).isEqualTo("2026-08-01");
		assertThat(d(wide.get(0).get("won").get("tons"))).isEqualByComparingTo("0");
		assertThat(d(wide.get(4).get("missed").get("tons"))).isEqualByComparingTo("0");
		// Default range: the current month only.
		assertThat(report("monthly-tons", "", managerToken).get("months")).hasSize(1);
	}

	@Test
	void monthlyTonsFiltersAndScope() throws Exception {
		JsonNode rep2Only = report("monthly-tons", RANGE + "&repId=" + rep2.getId(), managerToken).get("months");
		assertThat(d(rep2Only.get(1).get("won").get("tons"))).isEqualByComparingTo("20");
		assertThat(d(rep2Only.get(1).get("missed").get("tons"))).isEqualByComparingTo("7");
		// A rep sees own data without asking; another rep's id is 403.
		JsonNode mine = report("monthly-tons", RANGE, rep2Token).get("months");
		assertThat(d(mine.get(1).get("won").get("tons"))).isEqualByComparingTo("20");
		api(403, "GET", "/api/reports/monthly-tons?" + RANGE + "&repId=" + rep1.getId(), null, rep2Token);
		// country and category
		JsonNode fr = report("monthly-tons", RANGE + "&country=fr", managerToken).get("months");
		assertThat(d(fr.get(1).get("won").get("tons"))).isEqualByComparingTo("26"); // B 6 + F 20
		JsonNode wire = report("monthly-tons", RANGE + "&category=GALVANIZED_WIRE", managerToken).get("months");
		assertThat(d(wire.get(1).get("won").get("tons"))).isEqualByComparingTo("30");
		JsonNode mesh = report("monthly-tons", RANGE + "&category=WELDED_MESH_PANEL", managerToken).get("months");
		assertThat(d(mesh.get(1).get("won").get("tons"))).isEqualByComparingTo("0");
		// Validation
		assertThat(api(400, "GET", "/api/reports/monthly-tons?from=2026-11-30&to=2026-11-01", null, managerToken).get("code")
				.asString()).isEqualTo("VALIDATION_ERROR");
		api(400, "GET", "/api/reports/monthly-tons?category=NOPE", null, managerToken);
	}

	// ----------------------------------------------------------------------------------- BE-16

	@Test
	void quotedOutcomeAddsUpAndCountsThePartialShortfallAsMissed() throws Exception {
		// Cohort: sent 10-01..11-30 = A 10, B 10, C 8, D 5, E2 4, F 20, G 7 (E is re-quoted and left out) = 64 t.
		JsonNode r = report("quoted-outcome", RANGE, managerToken);
		assertThat(r.get("quoted").get("count").asInt()).isEqualTo(7);
		assertThat(d(r.get("quoted").get("tons"))).isEqualByComparingTo("64");
		assertThat(d(r.get("won").get("tons"))).isEqualByComparingTo("40"); // A 10 + B 6 + E2 4 + F 20
		JsonNode missed = r.get("missed");
		assertThat(d(missed.get("tons"))).isEqualByComparingTo("19"); // C 8 + G 7 + B shortfall 4
		assertThat(d(missed.get("partialShortfall").get("tons"))).isEqualByComparingTo("4");
		assertThat(d(r.get("open").get("tons"))).isEqualByComparingTo("5"); // D
		assertThat(d(r.get("other").get("tons"))).isEqualByComparingTo("0");
		BigDecimal sum = d(r.get("won").get("tons")).add(d(missed.get("tons"))).add(d(r.get("open").get("tons")))
				.add(d(r.get("other").get("tons")));
		assertThat(sum).isEqualByComparingTo(d(r.get("quoted").get("tons")));
	}

	@Test
	void quotedOutcomeScopeAndPeriod() throws Exception {
		JsonNode rep2Data = report("quoted-outcome", RANGE + "&repId=" + rep2.getId(), managerToken);
		assertThat(d(rep2Data.get("quoted").get("tons"))).isEqualByComparingTo("27");
		assertThat(d(rep2Data.get("won").get("tons"))).isEqualByComparingTo("20");
		assertThat(d(rep2Data.get("missed").get("tons"))).isEqualByComparingTo("7");
		assertThat(d(report("quoted-outcome", RANGE, rep2Token).get("quoted").get("tons"))).isEqualByComparingTo("27");
		api(403, "GET", "/api/reports/quoted-outcome?" + RANGE + "&repId=" + rep1.getId(), null, rep2Token);
		// Only quotes sent in November: D 5 (open) and E2 4 (won).
		JsonNode nov = report("quoted-outcome", "from=2026-11-01&to=2026-11-30", managerToken);
		assertThat(d(nov.get("quoted").get("tons"))).isEqualByComparingTo("9");
		assertThat(d(nov.get("open").get("tons"))).isEqualByComparingTo("5");
		assertThat(d(nov.get("won").get("tons"))).isEqualByComparingTo("4");
		// Empty period: zeros, not an error.
		JsonNode empty = report("quoted-outcome", "from=2025-01-01&to=2025-01-31", managerToken);
		assertThat(empty.get("quoted").get("count").asInt()).isZero();
		assertThat(d(empty.get("missed").get("partialShortfall").get("tons"))).isEqualByComparingTo("0");
		api(400, "GET", "/api/reports/quoted-outcome?from=2026-11-30&to=2026-11-01", null, managerToken);
	}
}
