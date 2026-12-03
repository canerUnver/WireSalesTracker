package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

/**
 * Server-side sorting, the competitor filter, filterOptions, missedByCurrency and the CSV order of the missed and won
 * lists, plus the Turkish error texts. Fixture (November 2026):
 *
 * <pre>
 * rep1 Can Rep : A "Dal GmbH" DE USD 10 t x 100 = 1000 lost PRICE, competitor CN, 11-05
 *                B "Çelik GmbH" DE EUR 5 t x 500 = 2500 lost COMPETITOR, competitor IN, 11-06
 *                C "Cam GmbH" DE USD 20 t x 100 = 2000 lost PRICE, competitor CN, 11-07
 * rep2 Deniz Rep: D "Zeta GmbH" FR USD 1 t x 50 = 50 lost PRICE, competitor EG, 11-08
 * won: WA Dal USD 1000 11-02 | WB Çelik EUR 2500 11-03 | WC Cam USD 2000 11-04 (all rep1)
 * </pre>
 */
class MissedWonListSortIntegrationTest extends AbstractReportIntegrationTest {

	private static final String NOV = "from=2026-11-01&to=2026-11-30";

	String a;
	String b;
	String c;
	String d;
	String wa;
	String wb;
	String wc;
	String camId;

	@BeforeEach
	void fixture() throws Exception {
		String dal = customer(rep1Token, "Dal GmbH", "DE");
		String celik = customer(rep1Token, "Çelik GmbH", "DE");
		camId = customer(rep1Token, "Cam GmbH", "DE");
		String zeta = customer(rep2Token, "Zeta GmbH", "FR");
		LocalDate sent = LocalDate.of(2026, 11, 1);

		a = sent(rep1Token, dal, "USD", "10", "100", sent);
		lostTo(rep1Token, a, "PRICE", "CN", LocalDate.of(2026, 11, 5));
		b = sent(rep1Token, celik, "EUR", "5", "500", sent);
		lostTo(rep1Token, b, "COMPETITOR", "IN", LocalDate.of(2026, 11, 6));
		c = sent(rep1Token, camId, "USD", "20", "100", sent);
		lostTo(rep1Token, c, "PRICE", "CN", LocalDate.of(2026, 11, 7));
		d = sent(rep2Token, zeta, "USD", "1", "50", sent);
		lostTo(rep2Token, d, "PRICE", "EG", LocalDate.of(2026, 11, 8));

		wa = sent(rep1Token, dal, "USD", "10", "100", sent);
		won(rep1Token, wa, LocalDate.of(2026, 11, 2), null);
		wb = sent(rep1Token, celik, "EUR", "5", "500", sent);
		won(rep1Token, wb, LocalDate.of(2026, 11, 3), null);
		wc = sent(rep1Token, camId, "USD", "20", "100", sent);
		won(rep1Token, wc, LocalDate.of(2026, 11, 4), null);
	}

	private void lostTo(String token, String id, String reason, String origin, LocalDate missedAt) throws Exception {
		Map<String, Object> body = followUp("REJECTED", null);
		body.put("lostReason", reason);
		body.put("competitorOrigin", origin);
		followUp(token, id, body);
		jdbc.update("update quote set missed_at = ? where id = ?::uuid", missedAt, id);
	}

	private List<String> missedOrder(String query, String token) throws Exception {
		return report("missed", NOV + "&" + query, token).get("list").get("items").valueStream()
				.map(n -> n.get("quoteId").asString()).toList();
	}

	private List<String> wonOrder(String query, String token) throws Exception {
		return report("won", NOV + "&" + query, token).get("list").get("items").valueStream()
				.map(n -> n.get("quoteId").asString()).toList();
	}

	// ------------------------------------------------------------------ sorting

	@Test
	void missedDefaultsToNewestFirstAndSortsByEveryKey() throws Exception {
		assertThat(missedOrder("", managerToken)).containsExactly(d, c, b, a);
		assertThat(missedOrder("sort=date&dir=asc", managerToken)).containsExactly(a, b, c, d);
		// Turkish collation: Cam, Çelik, Dal, Zeta (a plain code point sort would put Çelik last).
		assertThat(missedOrder("sort=customer&dir=asc", managerToken)).containsExactly(c, b, a, d);
		assertThat(missedOrder("sort=customer&dir=desc", managerToken)).containsExactly(d, a, b, c);
		// Same key: newest first as the tie-breaker.
		assertThat(missedOrder("sort=rep&dir=asc", managerToken)).containsExactly(c, b, a, d);
		assertThat(missedOrder("sort=rep&dir=desc", managerToken)).containsExactly(d, c, b, a);
		assertThat(missedOrder("sort=status", managerToken)).containsExactly(d, c, b, a);
		assertThat(missedOrder("sort=reason&dir=asc", managerToken)).containsExactly(b, d, c, a);
		assertThat(missedOrder("sort=competitor&dir=asc", managerToken)).containsExactly(c, a, d, b);
		assertThat(missedOrder("sort=tons&dir=desc", managerToken)).containsExactly(c, a, b, d);
		assertThat(missedOrder("sort=tons&dir=asc", managerToken)).containsExactly(d, b, a, c);
	}

	@Test
	void valueSortsByCurrencyFirstThenAmount() throws Exception {
		// EUR before USD ascending; amounts of different currencies are never compared.
		assertThat(missedOrder("sort=value&dir=asc", managerToken)).containsExactly(b, d, a, c);
		assertThat(missedOrder("sort=value&dir=desc", managerToken)).containsExactly(c, a, d, b);
		assertThat(wonOrder("sort=value&dir=asc", managerToken)).containsExactly(wb, wa, wc);
		assertThat(wonOrder("sort=value&dir=desc", managerToken)).containsExactly(wc, wa, wb);
	}

	@Test
	void wonSortsByEveryKey() throws Exception {
		assertThat(wonOrder("", managerToken)).containsExactly(wc, wb, wa);
		assertThat(wonOrder("sort=date&dir=asc", managerToken)).containsExactly(wa, wb, wc);
		assertThat(wonOrder("sort=customer&dir=asc", managerToken)).containsExactly(wc, wb, wa);
		assertThat(wonOrder("sort=rep", managerToken)).containsExactly(wc, wb, wa);
		assertThat(wonOrder("sort=tons&dir=desc", managerToken)).containsExactly(wc, wa, wb);
		assertThat(wonOrder("sort=incoterm&dir=asc", managerToken)).containsExactly(wc, wb, wa);
	}

	@Test
	void sortAppliesAcrossPages() throws Exception {
		assertThat(missedOrder("sort=customer&dir=asc&size=2&page=0", managerToken)).containsExactly(c, b);
		assertThat(missedOrder("sort=customer&dir=asc&size=2&page=1", managerToken)).containsExactly(a, d);
	}

	@Test
	void unknownSortKeyOrDirectionIs400() throws Exception {
		for (String path : List.of("missed", "won")) {
			JsonNode e = api(400, "GET", "/api/reports/" + path + "?" + NOV + "&sort=bogus", null, managerToken);
			assertThat(e.get("code").asString()).isEqualTo("VALIDATION_ERROR");
			assertThat(e.get("details").get("fields").has("sort")).isTrue();
			JsonNode e2 = api(400, "GET", "/api/reports/" + path + "?" + NOV + "&dir=sideways", null, managerToken);
			assertThat(e2.get("details").get("fields").has("dir")).isTrue();
			api(400, "GET", "/api/reports/" + path + "?" + NOV + "&format=csv&sort=bogus", null, managerToken);
		}
		// Keys of the other report are not accepted.
		api(400, "GET", "/api/reports/won?" + NOV + "&sort=reason", null, managerToken);
		api(400, "GET", "/api/reports/missed?" + NOV + "&sort=incoterm", null, managerToken);
	}

	@Test
	void itemsCarryTheCustomerId() throws Exception {
		JsonNode missed = report("missed", NOV + "&sort=customer&dir=asc", managerToken).get("list").get("items");
		assertThat(missed.get(0).get("customerId").asString()).isEqualTo(camId);
		assertThat(missed.get(0).get("customer").asString()).isEqualTo("Cam GmbH");
		JsonNode won = report("won", NOV + "&sort=customer&dir=asc", managerToken).get("list").get("items");
		assertThat(won.get(0).get("customerId").asString()).isEqualTo(camId);
	}

	// ------------------------------------------------------------------ filters, options, summary

	@Test
	void competitorFilterNarrowsListAndSummary() throws Exception {
		JsonNode r = report("missed", NOV + "&competitor=CN", managerToken);
		assertThat(r.get("list").get("totalItems").asInt()).isEqualTo(2);
		assertThat(r.get("summary").get("missed").get("count").asInt()).isEqualTo(2);
		assertThat(missedOrder("competitor=IN", managerToken)).containsExactly(b);
		assertThat(missedOrder("competitor=CN&sort=tons&dir=asc", managerToken)).containsExactly(a, c);
		api(400, "GET", "/api/reports/missed?" + NOV + "&competitor=XX", null, managerToken);
	}

	@Test
	void filterOptionsListWhatIsPresentAndIgnoreOtherFilters() throws Exception {
		JsonNode o = report("missed", NOV + "&competitor=CN", managerToken).get("filterOptions");
		assertThat(strings(o.get("reasons"))).containsExactly("COMPETITOR", "PRICE");
		assertThat(strings(o.get("competitorOrigins"))).containsExactly("CN", "EG", "IN");
		assertThat(strings(o.get("countries"))).containsExactly("DE", "FR");
		assertThat(o.get("reps").size()).isEqualTo(2);
		assertThat(o.get("reps").get(0).get("repName").asString()).isEqualTo("Can Rep");
		assertThat(o.get("reps").get(0).get("repId").asString()).isEqualTo(rep1.getId().toString());
		assertThat(o.get("reps").get(1).get("repName").asString()).isEqualTo("Deniz Rep");
		// Outside the period there is nothing to choose from.
		JsonNode empty = report("missed", "from=2026-12-01&to=2026-12-31", managerToken).get("filterOptions");
		assertThat(empty.get("reasons").size()).isZero();
		assertThat(empty.get("reps").size()).isZero();
	}

	@Test
	void aRepSeesFilterOptionsOfOwnQuotesOnly() throws Exception {
		JsonNode o = report("missed", NOV, rep2Token).get("filterOptions");
		assertThat(strings(o.get("reasons"))).containsExactly("PRICE");
		assertThat(strings(o.get("competitorOrigins"))).containsExactly("EG");
		assertThat(strings(o.get("countries"))).containsExactly("FR");
		assertThat(o.get("reps").size()).isEqualTo(1);
		assertThat(o.get("reps").get(0).get("repName").asString()).isEqualTo("Deniz Rep");

		JsonNode o1 = report("missed", NOV, rep1Token).get("filterOptions");
		assertThat(strings(o1.get("competitorOrigins"))).containsExactly("CN", "IN");
		assertThat(strings(o1.get("countries"))).containsExactly("DE");
		assertThat(o1.get("reps").size()).isEqualTo(1);
	}

	@Test
	void missedByCurrencyNeverSumsAcrossCurrencies() throws Exception {
		JsonNode list = report("missed", NOV, managerToken).get("summary").get("missedByCurrency");
		assertThat(list.size()).isEqualTo(2);
		assertThat(list.get(0).get("currency").asString()).isEqualTo("EUR");
		assertThat(list.get(0).get("count").asInt()).isEqualTo(1);
		assertThat(list.get(0).get("tons").asString()).isEqualTo("5.000");
		assertThat(list.get(0).get("tonsIncomplete").asInt()).isZero();
		assertThat(list.get(0).get("value").asString()).isEqualTo("2500.00");
		assertThat(list.get(1).get("currency").asString()).isEqualTo("USD");
		assertThat(list.get(1).get("count").asInt()).isEqualTo(3);
		assertThat(list.get(1).get("tons").asString()).isEqualTo("31.000");
		assertThat(list.get(1).get("value").asString()).isEqualTo("3050.00");

		JsonNode mine = report("missed", NOV, rep2Token).get("summary").get("missedByCurrency");
		assertThat(mine.size()).isEqualTo(1);
		assertThat(mine.get(0).get("count").asInt()).isEqualTo(1);
	}

	// ------------------------------------------------------------------ CSV

	@Test
	void csvHonoursSortAndFilters() throws Exception {
		String[] sorted = csv("/api/reports/missed?format=csv&" + NOV + "&sort=customer&dir=asc", managerToken);
		assertThat(sorted).hasSize(5);
		assertThat(sorted[0]).startsWith("quoteId,quoteNo,customerId,customer,");
		assertThat(customerColumn(sorted)).containsExactly("Cam GmbH", "Çelik GmbH", "Dal GmbH", "Zeta GmbH");

		String[] desc = csv("/api/reports/missed?format=csv&" + NOV + "&sort=value&dir=desc", managerToken);
		assertThat(customerColumn(desc)).containsExactly("Cam GmbH", "Dal GmbH", "Zeta GmbH", "Çelik GmbH");

		String[] filtered = csv("/api/reports/missed?format=csv&" + NOV + "&competitor=CN&sort=tons&dir=asc", managerToken);
		assertThat(customerColumn(filtered)).containsExactly("Dal GmbH", "Cam GmbH");

		String[] won = csv("/api/reports/won?format=csv&" + NOV + "&sort=customer&dir=desc", managerToken);
		assertThat(customerColumn(won)).containsExactly("Dal GmbH", "Çelik GmbH", "Cam GmbH");
	}

	private static List<String> customerColumn(String[] csvLines) {
		return java.util.Arrays.stream(csvLines).skip(1).map(l -> l.split(",")[3]).toList();
	}

	private String[] csv(String path, String token) throws Exception {
		MvcResult result = run(req("GET", path, null, token, "10.0.2.1"));
		assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
		byte[] body = result.getResponse().getContentAsByteArray();
		return new String(body, 3, body.length - 3, StandardCharsets.UTF_8).split("\r\n");
	}

	private static List<String> strings(JsonNode array) {
		return array.valueStream().map(JsonNode::asString).toList();
	}

	// ------------------------------------------------------------------ Turkish texts

	@Test
	void errorTextsAreTurkishWhateverTheAcceptLanguage() throws Exception {
		// Bean Validation (missing name) and the problem-detail message.
		MvcResult result = run(req("POST", "/api/customers", Map.of("name", "", "countryCode", "DE"), rep1Token, "10.0.2.1")
				.header("Accept-Language", "en-US"));
		assertThat(result.getResponse().getStatus()).isEqualTo(400);
		JsonNode e = json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
		assertThat(e.get("code").asString()).isEqualTo("VALIDATION_ERROR");
		assertThat(e.get("message").asString()).isEqualTo("Girilen bilgilerde hata var. Lütfen alanları kontrol edin.");
		assertThat(e.get("details").get("fields").get("name").asString()).isEqualTo("Bu alan zorunlu.");

		// Service-layer field message, 404 and 403 texts.
		JsonNode bad = api(400, "GET", "/api/reports/missed?" + NOV + "&page=-1", null, managerToken);
		assertThat(bad.get("details").get("fields").get("page").asString()).isEqualTo("0 veya daha büyük olmalıdır.");
		JsonNode notFound = api(404, "GET", "/api/quotes/00000000-0000-0000-0000-000000000000", null, rep1Token);
		assertThat(notFound.get("code").asString()).isEqualTo("NOT_FOUND");
		assertThat(notFound.get("message").asString()).isEqualTo("Kayıt bulunamadı.");
		JsonNode forbidden = api(403, "GET", "/api/reports/missed?repId=" + rep2.getId(), null, rep1Token);
		assertThat(forbidden.get("message").asString()).isEqualTo("Bu işlem için yetkiniz yok.");

		// Quote rule texts.
		String id = createDraft(rep1Token, draft(camId, line("TON", "1", "10", null))).get("id").asString();
		JsonNode sendError = api(400, "POST", "/api/quotes/" + id + "/send", Map.of("sentAt", "2099-01-01"), rep1Token);
		assertThat(sendError.get("details").get("fields").get("sentAt").asString()).isEqualTo("Gelecek bir tarih olamaz.");
	}
}
