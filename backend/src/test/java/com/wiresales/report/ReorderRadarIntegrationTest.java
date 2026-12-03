package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** R30 Reorder radar (today = 2026-11-09), plus the customer segment, group name and contact rules. */
class ReorderRadarIntegrationTest extends AbstractReportIntegrationTest {

	String late;
	String onTrack;
	String irregular;
	String dormant;
	String seasonal;
	String other;

	private void win(String token, String customerId, int daysAgo) throws Exception {
		LocalDate d = TODAY.minusDays(daysAgo);
		String id = sent(token, customerId, "USD", "10", "900", d);
		won(token, id, d, null);
	}

	@BeforeEach
	void fixture() throws Exception {
		late = customer(rep1Token, "Late Co", "DE");
		win(rep1Token, late, 100);
		win(rep1Token, late, 70);
		win(rep1Token, late, 40); // median 30 days, 40 elapsed > 36
		onTrack = customer(rep1Token, "On Track Co", "DE");
		win(rep1Token, onTrack, 50);
		win(rep1Token, onTrack, 30);
		win(rep1Token, onTrack, 10);
		irregular = customer(rep1Token, "Irregular Co", "FR");
		win(rep1Token, irregular, 20);
		win(rep1Token, irregular, 10);
		dormant = customer(rep1Token, "Dormant Co", "FR");
		win(rep1Token, dormant, 200);
		seasonal = customer(rep1Token, "Fence Co", "FR");
		api(200, "PATCH", "/api/customers/" + seasonal, Map.of("segment", "FENCE_INSTALLER"), rep1Token);
		win(rep1Token, seasonal, 375);
		String q = sent(rep1Token, seasonal, "USD", "5", "900", TODAY.minusDays(20));
		lost(rep1Token, q, "PRICE", TODAY.minusDays(19));
		other = customer(rep2Token, "Other Rep Co", "DE");
		win(rep2Token, other, 100);
		win(rep2Token, other, 70);
		win(rep2Token, other, 40);
	}

	private JsonNode item(JsonNode report, String customerId) {
		for (JsonNode i : report.get("items")) {
			if (i.get("customerId").asString().equals(customerId)) {
				return i;
			}
		}
		return null;
	}

	@Test
	void classifiesCustomersAndComputesTheRepeatRate() throws Exception {
		JsonNode r = report("reorder-radar", "repId=" + rep1.getId(), managerToken);
		JsonNode l = item(r, late);
		assertThat(l.get("status").asString()).isEqualTo("LATE");
		assertThat(l.get("medianDaysBetweenWins").asString()).isEqualTo("30.0");
		assertThat(l.get("expectedNextOrder").asString()).isEqualTo(TODAY.minusDays(10).toString());
		assertThat(l.get("daysLate").asInt()).isEqualTo(10);
		assertThat(l.get("winsLast12Months").asInt()).isEqualTo(3);
		assertThat(l.get("wonTonsLast12Months").asString()).isEqualTo("30.000");
		assertThat(l.get("hasOpenQuote").asBoolean()).isFalse();
		assertThat(item(r, onTrack).get("status").asString()).isEqualTo("ON_TRACK");
		assertThat(item(r, irregular).get("status").asString()).isEqualTo("IRREGULAR");
		assertThat(item(r, irregular).get("medianDaysBetweenWins").isNull()).isTrue();
		assertThat(item(r, dormant).get("status").asString()).isEqualTo("DORMANT");
		assertThat(item(r, seasonal).get("status").asString()).isEqualTo("SEASONAL_LATE");
		assertThat(item(r, other)).isNull();
		assertThat(r.get("repeatRate").get("customersWithWin").asInt()).isEqualTo(4);
		assertThat(r.get("repeatRate").get("repeatCustomers").asInt()).isEqualTo(3);
		assertThat(r.get("repeatRate").get("rate").asString()).isEqualTo("0.7500");
		assertThat(r.get("counts").get("LATE").asInt()).isEqualTo(1);
	}

	@Test
	void anOpenQuoteOrACancelledOrderChangesTheOutcome() throws Exception {
		// An open quote suppresses LATE.
		String id = createDraft(rep1Token, draftWith(late, "currency", "USD", line("TON", "5", "900", null))).get("id")
				.asString();
		assertThat(item(report("reorder-radar", "", rep1Token), late).get("status").asString()).isEqualTo("ON_TRACK");
		assertThat(item(report("reorder-radar", "", rep1Token), late).get("hasOpenQuote").asBoolean()).isTrue();
		api(200, "POST", "/api/quotes/" + id + "/not-quoted", Map.of("reason", "CAPACITY"), rep1Token);
		// The most recent win is cancelled: it no longer counts, the customer has 2 wins left.
		String lastWin = jdbc.queryForObject(
				"select id::text from quote where customer_id = ?::uuid and status = 'WON' order by won_at desc limit 1",
				String.class, late);
		api(200, "POST", "/api/quotes/" + lastWin + "/order/cancel", Map.of("reason", "NO_ADVANCE"), rep1Token);
		JsonNode after = item(report("reorder-radar", "", rep1Token), late);
		assertThat(after.get("winsTotal").asInt()).isEqualTo(2);
		assertThat(after.get("status").asString()).isEqualTo("IRREGULAR");
	}

	@Test
	void filtersAndScope() throws Exception {
		JsonNode mine = report("reorder-radar", "", rep1Token);
		assertThat(item(mine, other)).isNull();
		api(403, "GET", "/api/reports/reorder-radar?repId=" + rep2.getId(), null, rep1Token);
		JsonNode all = report("reorder-radar", "", managerToken);
		assertThat(item(all, other).get("status").asString()).isEqualTo("LATE");
		JsonNode fr = report("reorder-radar", "country=FR&segment=FENCE_INSTALLER", managerToken);
		assertThat(fr.get("items")).hasSize(1);
		assertThat(report("reorder-radar", "category=WELDED_FENCE_ROLL", managerToken).get("items")).isEmpty();
	}

	@Test
	void dormantDaysIsASetting() throws Exception {
		api(200, "PUT", "/api/settings/reorder.dormantDays", Map.of("value", "30"), managerToken);
		JsonNode r = report("reorder-radar", "", rep1Token);
		assertThat(r.get("dormantDays").asInt()).isEqualTo(30);
		assertThat(item(r, late).get("status").asString()).isEqualTo("DORMANT"); // last quote 40 days ago
		assertThat(item(r, onTrack).get("status").asString()).isEqualTo("ON_TRACK");
	}

	@Test
	void customerSegmentGroupNameAndContacts() throws Exception {
		JsonNode c = api(200, "PATCH", "/api/customers/" + onTrack, Map.of("segment", "DISTRIBUTOR", "groupName", " Holding "),
				rep1Token);
		assertThat(c.get("segment").asString()).isEqualTo("DISTRIBUTOR");
		assertThat(c.get("groupName").asString()).isEqualTo("Holding");
		assertThat(api(200, "PATCH", "/api/customers/" + onTrack, Map.of("groupName", " "), rep1Token).get("groupName").isNull())
				.isTrue();

		String path = "/api/customers/" + onTrack + "/contacts";
		JsonNode first = api(201, "POST", path,
				Map.of("name", "Ayse", "role", "PURCHASING", "email", "a@x.com", "whatsApp", true, "language", "tr"), rep1Token);
		assertThat(first.get("primary").asBoolean()).isTrue();
		JsonNode second = api(201, "POST", path, Map.of("name", "Bob", "role", "FINANCE", "primary", true), rep1Token);
		assertThat(second.get("primary").asBoolean()).isTrue();
		JsonNode list = api(200, "GET", path, null, rep1Token);
		assertThat(list).hasSize(2);
		assertThat(list.get(0).get("name").asString()).isEqualTo("Bob");
		assertThat(list.get(1).get("primary").asBoolean()).isFalse();
		api(400, "POST", path, Map.of("name", "Bad", "email", "nope"), rep1Token);
		api(400, "POST", path, Map.of("role", "OWNER"), rep1Token);
		// owner or manager only
		api(404, "GET", path, null, rep2Token);
		api(404, "POST", path, Map.of("name", "Spy"), rep2Token);
		api(200, "PUT", path + "/" + first.get("id").asString(), Map.of("name", "Ayse K.", "role", "OWNER"), managerToken);
		api(204, "DELETE", path + "/" + second.get("id").asString(), null, rep1Token);
		assertThat(api(200, "GET", path, null, rep1Token)).hasSize(1);
	}

	private java.util.List<String> customers(JsonNode report) {
		java.util.List<String> names = new java.util.ArrayList<>();
		report.get("items").forEach(i -> names.add(i.get("customer").asString()));
		return names;
	}

	@Test
	void filtersByStatusPagesAndKeepsTheCountChipsOfTheWholeScope() throws Exception {
		String scope = "repId=" + rep1.getId();
		JsonNode all = report("reorder-radar", scope, managerToken);
		assertThat(all.get("totalItems").asInt()).isEqualTo(5);
		assertThat(all.get("page").asInt()).isZero();
		assertThat(all.get("size").asInt()).isEqualTo(50);
		assertThat(all.get("items")).hasSize(5);

		JsonNode lateOnly = report("reorder-radar", scope + "&status=LATE", managerToken);
		assertThat(customers(lateOnly)).containsExactly("Late Co");
		assertThat(lateOnly.get("totalItems").asInt()).isEqualTo(1);
		assertThat(lateOnly.get("counts").get("ON_TRACK").asInt()).isEqualTo(1); // the chips still count everything
		assertThat(lateOnly.get("repeatRate").get("customersWithWin").asInt()).isEqualTo(4);

		JsonNode second = report("reorder-radar", scope + "&size=2&page=1", managerToken);
		assertThat(second.get("items")).hasSize(2);
		assertThat(second.get("totalItems").asInt()).isEqualTo(5);
		assertThat(second.get("page").asInt()).isEqualTo(1);
		assertThat(second.get("size").asInt()).isEqualTo(2);
		assertThat(report("reorder-radar", scope + "&size=2&page=2", managerToken).get("items")).hasSize(1);
		assertThat(report("reorder-radar", scope + "&size=500", managerToken).get("size").asInt()).isEqualTo(100);
	}

	@Test
	void sortsOnTheServerByTheFourKeysWithMissingValuesLast() throws Exception {
		String scope = "repId=" + rep1.getId();
		assertThat(customers(report("reorder-radar", scope + "&sort=customer", managerToken)))
				.containsExactly("Dormant Co", "Fence Co", "Irregular Co", "Late Co", "On Track Co");
		assertThat(customers(report("reorder-radar", scope + "&sort=customer&dir=desc", managerToken)))
				.containsExactly("On Track Co", "Late Co", "Irregular Co", "Fence Co", "Dormant Co");
		assertThat(customers(report("reorder-radar", scope + "&sort=lastWonAt&dir=desc", managerToken)))
				.containsExactly("Irregular Co", "On Track Co", "Late Co", "Dormant Co", "Fence Co");
		assertThat(customers(report("reorder-radar", scope + "&sort=expectedNextOrder", managerToken)))
				.containsExactly("Late Co", "On Track Co", "Dormant Co", "Fence Co", "Irregular Co");
		assertThat(customers(report("reorder-radar", scope + "&sort=expectedNextOrder&dir=desc", managerToken)))
				.containsExactly("On Track Co", "Late Co", "Dormant Co", "Fence Co", "Irregular Co");
		assertThat(customers(report("reorder-radar", scope + "&sort=wonTons12m&dir=desc", managerToken)))
				.containsExactly("Late Co", "On Track Co", "Irregular Co", "Dormant Co", "Fence Co");
		// Sorting happens before paging.
		assertThat(customers(report("reorder-radar", scope + "&sort=customer&size=2&page=1", managerToken)))
				.containsExactly("Irregular Co", "Late Co");
		api(400, "GET", "/api/reports/reorder-radar?sort=rep", null, managerToken);
		api(400, "GET", "/api/reports/reorder-radar?sort=customer&dir=up", null, managerToken);
	}
}
