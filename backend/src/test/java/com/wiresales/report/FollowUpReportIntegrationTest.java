package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * R5 Follow-up discipline (today = Monday 2026-11-09). rep1: A sent 11-04 and B sent 11-02 each followed up today (B
 * twice, PHONE then EMAIL); C and D are overdue (4 and 2 days); E expired without any contact; F expired after one
 * follow-up; G won after one follow-up. rep2 has one overdue quote.
 */
class FollowUpReportIntegrationTest extends AbstractReportIntegrationTest {

	private static final String NOV = "from=2026-11-01&to=2026-11-30";

	@BeforeEach
	void fixture() throws Exception {
		String c1 = customer(rep1Token, "Follow Buyer", "DE");
		String c2 = customer(rep2Token, "Other Buyer", "FR");

		String a = sent(rep1Token, c1, "USD", "10", "900", LocalDate.of(2026, 11, 4));
		followUp(rep1Token, a, followUp("NO_RESPONSE", "2026-11-12"));
		String b = sent(rep1Token, c1, "USD", "10", "900", LocalDate.of(2026, 11, 2));
		followUp(rep1Token, b, followUp("NO_RESPONSE", "2026-11-12"));
		Map<String, Object> email = followUp("CUSTOMER_CONSIDERING", "2026-11-13");
		email.put("channel", "EMAIL");
		followUp(rep1Token, b, email);

		String cc = sent(rep1Token, c1, "USD", "10", "900", TODAY);
		jdbc.update("update quote set next_follow_up_date = ? where id = ?::uuid", LocalDate.of(2026, 11, 5), cc);
		String d = sent(rep1Token, c1, "USD", "10", "900", TODAY);
		jdbc.update("update quote set next_follow_up_date = ? where id = ?::uuid", LocalDate.of(2026, 11, 7), d);

		String e = sent(rep1Token, c1, "USD", "10", "900", LocalDate.of(2026, 11, 1));
		expire(e, LocalDate.of(2026, 11, 7));
		String f = sent(rep1Token, c1, "USD", "10", "900", LocalDate.of(2026, 11, 1));
		followUp(rep1Token, f, followUp("NO_RESPONSE", "2026-11-12"));
		expire(f, LocalDate.of(2026, 11, 7));
		String g = sent(rep1Token, c1, "USD", "10", "900", LocalDate.of(2026, 11, 1));
		won(rep1Token, g, LocalDate.of(2026, 11, 5), null);

		String h = sent(rep2Token, c2, "USD", "10", "900", TODAY);
		jdbc.update("update quote set next_follow_up_date = ? where id = ?::uuid", LocalDate.of(2026, 11, 6), h);
	}

	@Test
	void followUpDisciplinePerRep() throws Exception {
		JsonNode r = report("follow-up", NOV, managerToken);
		assertThat(r.get("asOf").asString()).isEqualTo("2026-11-09");
		assertThat(r.get("reps").size()).isEqualTo(2);
		JsonNode row = repRow(r.get("reps"), rep1.getId().toString());

		assertThat(row.get("overdueNow").get("count").asInt()).isEqualTo(2);
		assertThat(row.get("overdueNow").get("medianDaysOverdue").asString()).isEqualTo("3.0");

		JsonNode logged = row.get("followUpsLogged");
		assertThat(logged.get("total").asInt()).isEqualTo(5);
		assertThat(logged.get("byChannel").get("PHONE").asInt()).isEqualTo(4);
		assertThat(logged.get("byChannel").get("EMAIL").asInt()).isEqualTo(1);
		assertThat(logged.get("byChannel").get("VISIT").asInt()).isZero();
		assertThat(logged.get("buckets").size()).isEqualTo(30);
		assertThat(logged.get("buckets").get(8).get("bucketStart").asString()).isEqualTo("2026-11-09");
		assertThat(logged.get("buckets").get(8).get("count").asInt()).isEqualTo(5);
		assertThat(logged.get("buckets").get(7).get("count").asInt()).isZero();

		// Business days from sentAt to the first follow-up: A 3, B 5, F 6, G 6 -> median 5.5.
		assertThat(row.get("medianBusinessDaysToFirstFollowUp").get("median").asString()).isEqualTo("5.5");
		assertThat(row.get("medianBusinessDaysToFirstFollowUp").get("n").asInt()).isEqualTo(4);

		// E and F reached EXPIRED; only E never had contact.
		assertThat(row.get("expiredWithoutContact").get("expired").asInt()).isEqualTo(2);
		assertThat(row.get("expiredWithoutContact").get("count").asInt()).isEqualTo(1);
		assertThat(row.get("expiredWithoutContact").get("percent").asString()).isEqualTo("50.0");

		// Decided in November: G (won), E, F (expired); follow-ups on them: G 1, F 1, E 0.
		assertThat(row.get("decidedQuotes").asInt()).isEqualTo(3);
		assertThat(row.get("followUpsPerDecidedQuote").asString()).isEqualTo("0.67");

		JsonNode other = repRow(r.get("reps"), rep2.getId().toString());
		assertThat(other.get("overdueNow").get("count").asInt()).isEqualTo(1);
		assertThat(other.get("followUpsLogged").get("total").asInt()).isZero();
		assertThat(other.get("followUpsPerDecidedQuote").isNull()).isTrue();
		assertThat(other.get("medianBusinessDaysToFirstFollowUp").get("median").isNull()).isTrue();
	}

	@Test
	void aRepSeesOnlyOwnRowAndCannotAskForAnotherRep() throws Exception {
		JsonNode mine = report("follow-up", NOV, rep2Token);
		assertThat(mine.get("reps").size()).isEqualTo(1);
		assertThat(mine.get("reps").get(0).get("repId").asString()).isEqualTo(rep2.getId().toString());
		assertThat(mine.get("reps").get(0).get("overdueNow").get("count").asInt()).isEqualTo(1);
		api(403, "GET", "/api/reports/follow-up?repId=" + rep1.getId(), null, rep2Token);

		JsonNode filtered = report("follow-up", NOV + "&repId=" + rep1.getId(), managerToken);
		assertThat(filtered.get("reps").size()).isEqualTo(1);
	}

	@Test
	void monthlyGranularityAndNothingOutsideThePeriod() throws Exception {
		JsonNode row = report("follow-up", NOV + "&granularity=MONTH&repId=" + rep1.getId(), managerToken).get("reps")
				.get(0);
		assertThat(row.get("followUpsLogged").get("buckets").size()).isEqualTo(1);
		assertThat(row.get("followUpsLogged").get("buckets").get(0).get("count").asInt()).isEqualTo(5);

		JsonNode later = report("follow-up", "from=2026-12-01&to=2026-12-31&repId=" + rep1.getId(), managerToken)
				.get("reps").get(0);
		assertThat(later.get("followUpsLogged").get("total").asInt()).isZero();
		assertThat(later.get("expiredWithoutContact").get("percent").isNull()).isTrue();
		// The overdue snapshot ignores the period.
		assertThat(later.get("overdueNow").get("count").asInt()).isEqualTo(2);
	}

	@Test
	void expiredWithoutContactIsAlsoGivenAsARatio() throws Exception {
		JsonNode row = repRow(report("follow-up", NOV, managerToken).get("reps"), rep1.getId().toString());
		JsonNode e = row.get("expiredWithoutContact");
		assertThat(e.get("percent").asString()).isEqualTo("50.0"); // percentage points, unchanged
		assertThat(e.get("ratio").asString()).isEqualTo("0.5000");
		JsonNode none = repRow(report("follow-up", NOV, managerToken).get("reps"), rep2.getId().toString());
		assertThat(none.get("expiredWithoutContact").get("ratio").isNull()).isTrue();
	}
}
