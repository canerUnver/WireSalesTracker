package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * BE-18: the approval list a manager decides from: filters (rep, country, text), five sorts, the default orders and the
 * decision facts per item. The approvals are inserted with SQL so that dates, totals and discounts are exact.
 *
 * <pre>
 * id  quote (customer, rep)         status    created  decided  max discount          reason
 * a1  q1 (Alpha DE, rep1) USD 20000 PENDING   T-5d              4.00 (line 1, below)  Cinli rakip
 * a2  q2 (Beta IT, rep1) EUR 50000 incompl.   PENDING T-3d      1.00                  Buyuk hacim
 * a3  q3 (Gama FR, rep2) USD 10000  PENDING   T-4d              6.50 (below)          Fuar
 * a4  q4 (Sahin TR, rep2) TRY 900000 APPROVED T-10d  T-2d       2.50                  Proje ihalesi
 * a5  q5 (Alpha DE, rep1) EUR 20000 incompl.  REJECTED T-9d T-1d 5.00                 Kayip riski
 * a6  q2                            APPROVED  T-12d    T-6d     3.00                  Stratejik
 * </pre>
 */
class PriceApprovalListIntegrationTest extends AbstractQuoteIntegrationTest {

	Instant now;
	String alpha;
	String beta;
	String gama;
	String sahin;
	String q1;
	String q2;
	String q3;
	String q4;
	String q5;
	String a1;
	String a2;
	String a3;
	String a4;
	String a5;
	String a6;

	@BeforeEach
	void fixture() throws Exception {
		now = clock.instant();
		alpha = customer(rep1Token, "Alpha Metall GmbH", "DE");
		beta = customer(rep1Token, "Beta Trafilati S.r.l.", "IT");
		gama = customer(rep2Token, "Gama Cloture SARL", "FR");
		sahin = customer(rep2Token, "Şahin Çelik Sanayi A.Ş.", "TR");

		Map<String, Object> mesh = line("TON", "5", "1100", null);
		mesh.put("productCategory", "WELDED_MESH_PANEL");
		q1 = quote(rep1Token, alpha, "USD", "20000.00", "20.000", false, line("TON", "10", "960", null), mesh);
		q2 = quote(rep1Token, beta, "EUR", "50000.00", "50.000", true, line("TON", "10", "990", null));
		q3 = quote(rep2Token, gama, "USD", "10000.00", "10.000", false, line("TON", "10", "935", null));
		q4 = quote(rep2Token, sahin, "TRY", "900000.00", "30.000", false, line("TON", "30", "30000", null));
		q5 = quote(rep1Token, alpha, "EUR", "20000.00", "20.000", true, line("TON", "20", "1000", null));

		a1 = approval(q1, rep1.getId(), "PENDING", "Çinli rakip daha ucuz teklif verdi", days(5), null,
				List.of(l("1000", "960", "970"), l("800", "784", "776")));
		a2 = approval(q2, rep1.getId(), "PENDING", "Büyük hacim, yıllık anlaşma", days(3), null,
				List.of(l("1000", "990", "970")));
		a3 = approval(q3, rep2.getId(), "PENDING", "Fuarda fiyat taahhüdü verildi", days(4), null,
				List.of(l("1000", "935", "970")));
		a4 = approval(q4, rep2.getId(), "APPROVED", "Proje ihalesi, marj dar", days(10), days(2),
				List.of(l("1000", "975", "970")));
		a5 = approval(q5, rep1.getId(), "REJECTED", "Müşteri kayıp riski", days(9), days(1),
				List.of(l("1000", "950", "970")));
		a6 = approval(q2, rep1.getId(), "APPROVED", "Stratejik müşteri", days(12), days(6),
				List.of(l("1000", "970", "970")));
	}

	// ------------------------------------------------------------------ fixtures

	private Instant days(int ago) {
		return now.minus(ago, ChronoUnit.DAYS);
	}

	private record Ln(BigDecimal list, BigDecimal price, BigDecimal floor) {
	}

	private static Ln l(String list, String price, String floor) {
		return new Ln(new BigDecimal(list), new BigDecimal(price), new BigDecimal(floor));
	}

	@SafeVarargs
	private String quote(String token, String customerId, String currency, String total, String tons, boolean incomplete,
			Map<String, Object>... lines) throws Exception {
		Map<String, Object> body = draft(customerId, lines);
		body.put("currency", currency);
		String id = createDraft(token, body).get("id").asString();
		jdbc.update("update quote set quote_total = ?::numeric, total_tons = ?::numeric, tons_incomplete = ? where id = ?",
				total, tons, incomplete, UUID.fromString(id));
		return id;
	}

	private String approval(String quoteId, UUID requestedBy, String status, String reason, Instant created, Instant decided,
			List<Ln> lines) {
		UUID id = UUID.randomUUID();
		jdbc.update("insert into price_approval (id, quote_id, requested_by, status, reason, decided_by, decided_at, created_at, "
				+ "updated_at, version) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 0)", id, UUID.fromString(quoteId), requestedBy, status,
				reason, decided == null ? null : manager.getId(), decided == null ? null : Timestamp.from(decided),
				Timestamp.from(created), Timestamp.from(decided == null ? created : decided));
		int no = 1;
		for (Ln x : lines) {
			BigDecimal pct = x.list().subtract(x.price()).multiply(BigDecimal.valueOf(100)).divide(x.list(), 2, RoundingMode.HALF_UP);
			jdbc.update("insert into price_approval_line (id, approval_id, line_no, price_per_ton, list_price_per_ton, "
					+ "floor_price_per_ton, discount_pct) values (?, ?, ?, ?, ?, ?, ?)", UUID.randomUUID(), id, no++, x.price(), x.list(),
					x.floor(), pct);
		}
		return id.toString();
	}

	private List<String> list(String query, String token) throws Exception {
		return ids(api(200, "GET", "/api/price-approvals" + query, null, token).get("items"));
	}

	private List<String> list(String query) throws Exception {
		return list(query, managerToken);
	}

	private List<String> of(String... ids) {
		return List.of(ids);
	}

	// ------------------------------------------------------------------ default orders

	@Test
	void pendingIsOldestFirstAndDecidedTabsNewestDecisionFirst() throws Exception {
		assertThat(list("?status=PENDING")).containsExactly(a1, a3, a2);
		assertThat(list("?status=APPROVED")).containsExactly(a4, a6);
		assertThat(list("?status=REJECTED")).containsExactly(a5);
		// Without a status the list stays newest request first, as before (the quote page relies on it).
		assertThat(list("")).containsExactly(a2, a3, a1, a5, a4, a6);
	}

	// ------------------------------------------------------------------ sorts

	@Test
	void sortByCreatedAtAndDecidedAt() throws Exception {
		assertThat(list("?status=PENDING&sort=createdAt,desc")).containsExactly(a2, a3, a1);
		assertThat(list("?status=PENDING&sort=createdAt,asc")).containsExactly(a1, a3, a2);
		assertThat(list("?status=PENDING&sort=createdAt")).containsExactly(a1, a3, a2); // no direction: ascending
		assertThat(list("?status=APPROVED&sort=decidedAt,asc")).containsExactly(a6, a4);
		assertThat(list("?status=APPROVED&sort=decidedAt,desc")).containsExactly(a4, a6);
		// Undecided requests (no decision date) come last in both directions.
		assertThat(list("?sort=decidedAt,desc").subList(0, 3)).containsExactly(a5, a4, a6);
		assertThat(list("?sort=decidedAt,asc").subList(0, 3)).containsExactly(a6, a4, a5);
	}

	@Test
	void sortByTotalGroupsByCurrencyThenAmount() throws Exception {
		// EUR < TRY < USD; inside USD the amount decides. Currencies are never compared by amount.
		assertThat(list("?status=PENDING&sort=total,asc")).containsExactly(a2, a3, a1);
		assertThat(list("?status=PENDING&sort=total,desc")).containsExactly(a1, a3, a2);
		assertThat(list("?sort=total,asc").subList(1, 3)).containsExactlyInAnyOrder(a2, a6); // 50000 EUR (two requests)
		List<String> all = list("?sort=total,asc");
		assertThat(all.indexOf(a5)).isLessThan(all.indexOf(a2)); // 20000 EUR before 50000 EUR
		assertThat(all.indexOf(a4)).isGreaterThan(all.indexOf(a2)).isLessThan(all.indexOf(a3)); // TRY between EUR and USD
	}

	@Test
	void sortByTonsPutsIncompleteTonsAfterCompleteOnesOfTheSameValue() throws Exception {
		assertThat(list("?status=PENDING&sort=tons,asc")).containsExactly(a3, a1, a2);
		assertThat(list("?status=PENDING&sort=tons,desc")).containsExactly(a2, a1, a3);
		// a1 (20 t, complete) and a5 (20 t, incomplete): complete first in both directions.
		List<String> asc = list("?sort=tons,asc");
		List<String> desc = list("?sort=tons,desc");
		assertThat(asc.indexOf(a1)).isLessThan(asc.indexOf(a5));
		assertThat(desc.indexOf(a1)).isLessThan(desc.indexOf(a5));
	}

	@Test
	void sortByLargestDiscount() throws Exception {
		assertThat(list("?status=PENDING&sort=maxDiscount,asc")).containsExactly(a2, a1, a3);
		assertThat(list("?status=PENDING&sort=maxDiscount,desc")).containsExactly(a3, a1, a2);
		// Over all six: 1.00 (a2), 2.50 (a4), 3.00 (a6), 4.00 (a1), 5.00 (a5), 6.50 (a3)
		assertThat(list("?sort=maxDiscount,asc")).containsExactly(a2, a4, a6, a1, a5, a3);
	}

	@Test
	void everySortEndsWithTheIdAsTieBreaker() throws Exception {
		// Two more requests with exactly the same date, total, tons and discount as a1.
		String t1 = approval(q1, rep1.getId(), "PENDING", "Aynı gün 1", days(5), null, List.of(l("1000", "960", "970")));
		String t2 = approval(q1, rep1.getId(), "PENDING", "Aynı gün 2", days(5), null, List.of(l("1000", "960", "970")));
		List<String> tied = jdbc.queryForList("select id::text from price_approval where id in (?::uuid, ?::uuid, ?::uuid) order by id",
				String.class, a1, t1, t2);
		for (String sort : List.of("createdAt,asc", "createdAt,desc", "total,asc", "total,desc", "tons,asc", "tons,desc",
				"maxDiscount,desc")) {
			List<String> got = list("?status=PENDING&size=50&sort=" + sort).stream().filter(tied::contains).toList();
			assertThat(got).as(sort).containsExactlyElementsOf(tied);
		}
		assertThat(list("?status=PENDING&sort=createdAt,asc&size=2&page=0")).containsExactly(tied.get(0), tied.get(1));
		assertThat(list("?status=PENDING&sort=createdAt,asc&size=2&page=1").get(0)).isEqualTo(tied.get(2));
	}

	// ------------------------------------------------------------------ filters

	@Test
	void filterByRepAndCountry() throws Exception {
		assertThat(list("?repId=" + rep1.getId())).containsExactlyInAnyOrder(a1, a2, a5, a6);
		assertThat(list("?repId=" + rep2.getId())).containsExactlyInAnyOrder(a3, a4);
		assertThat(list("?repId=" + rep1.getId() + "&status=PENDING")).containsExactly(a1, a2);
		assertThat(list("?country=DE")).containsExactlyInAnyOrder(a1, a5);
		assertThat(list("?country=de")).containsExactlyInAnyOrder(a1, a5);
		assertThat(list("?country=IT")).containsExactlyInAnyOrder(a2, a6);
		assertThat(list("?country=TR")).containsExactly(a4);
		assertThat(list("?country=NL")).isEmpty();
		assertThat(list("?country=DE&repId=" + rep2.getId())).isEmpty();
		// The total follows the filters, not the whole table.
		JsonNode page = api(200, "GET", "/api/price-approvals?country=DE&size=1", null, managerToken);
		assertThat(page.get("items")).hasSize(1);
		assertThat(page.get("totalItems").asLong()).isEqualTo(2);
	}

	@Test
	void searchByCustomerQuoteNumberAndReasonIgnoringCaseAndTurkishLetters() throws Exception {
		assertThat(list("?q=alpha")).containsExactlyInAnyOrder(a1, a5);
		assertThat(list("?q=ALPHA metall")).containsExactlyInAnyOrder(a1, a5);
		assertThat(list("?q=sahin celik")).containsExactly(a4); // customer "Şahin Çelik ..."
		assertThat(list("?q=ŞAHİN")).containsExactly(a4); // "ŞAHİN"
		assertThat(list("?q=cinli")).containsExactly(a1); // reason "Çinli rakip ..."
		assertThat(list("?q=ÇİNLİ")).containsExactly(a1); // "ÇİNLİ"
		assertThat(list("?q=buyuk hacim")).containsExactly(a2);
		assertThat(list("?q=YILLIK")).containsExactly(a2); // dotless i in the reason
		String quoteNo = api(200, "GET", "/api/quotes/" + q3, null, rep2Token).get("quoteNo").asString();
		assertThat(list("?q=" + quoteNo.toLowerCase())).containsExactly(a3);
		assertThat(list("?q=" + quoteNo.substring(quoteNo.length() - 3))).contains(a3);
		assertThat(list("?q=nothing-like-this")).isEmpty();
		assertThat(list("?q=%")).isEmpty(); // LIKE wildcards are literal
		assertThat(list("?q=  ")).hasSize(6); // blank text is no filter
		assertThat(list("?q=alpha&country=DE&status=REJECTED&sort=decidedAt,desc")).containsExactly(a5);
	}

	@Test
	void invalidValuesAreRejected() throws Exception {
		for (String bad : List.of("?sort=foo", "?sort=createdAt,sideways", "?sort=total,asc,x", "?sort=,asc", "?sort=CREATEDAT",
				"?country=DEU", "?country=1", "?repId=not-a-uuid", "?status=UNKNOWN", "?q=" + "x".repeat(101))) {
			assertThat(api(400, "GET", "/api/price-approvals" + bad, null, managerToken).get("code").asString()).as(bad)
					.isEqualTo("VALIDATION_ERROR");
		}
		// Also for a rep: the check does not depend on the role.
		api(400, "GET", "/api/price-approvals?sort=foo", null, rep1Token);
	}

	@Test
	void aRepSeesOnlyOwnRequestsWhateverTheFilters() throws Exception {
		assertThat(list("?status=PENDING", rep1Token)).containsExactly(a1, a2);
		assertThat(list("?sort=maxDiscount,desc", rep2Token)).containsExactly(a3, a4);
		assertThat(list("?repId=" + rep2.getId(), rep1Token)).isEmpty();
		assertThat(list("?repId=" + rep1.getId() + "&country=DE", rep1Token)).containsExactlyInAnyOrder(a1, a5);
		assertThat(list("?quoteId=" + q1, rep1Token)).containsExactly(a1);
		assertThat(list("?quoteId=" + q1, rep2Token)).isEmpty();
	}

	// ------------------------------------------------------------------ the decision facts

	private JsonNode item(String id) throws Exception {
		JsonNode items = api(200, "GET", "/api/price-approvals?size=50", null, managerToken).get("items");
		for (JsonNode n : items) {
			if (n.get("id").asString().equals(id)) {
				return n;
			}
		}
		throw new AssertionError("approval " + id + " not in the list");
	}

	@Test
	void itemsCarryTheDiscountPaymentIncotermAndTotals() throws Exception {
		JsonNode i1 = item(a1);
		assertThat(i1.get("maxDiscountPct").asString()).isEqualTo("4.00");
		assertThat(i1.get("maxDiscountPerTon").asString()).isEqualTo("40.00");
		assertThat(i1.get("belowFloor").asBoolean()).isTrue();
		assertThat(i1.get("paymentTerms").asString()).isEqualTo("%30 peşin + L/C");
		assertThat(i1.get("advancePercent").asInt()).isEqualTo(30);
		assertThat(i1.get("balanceMethod").asString()).isEqualTo("LC_AT_SIGHT");
		assertThat(i1.get("incoterm").asString()).isEqualTo("FOB");
		assertThat(i1.get("currency").asString()).isEqualTo("USD");
		assertThat(i1.get("quoteTotal").asString()).isEqualTo("20000.00");
		assertThat(i1.get("totalTons").asString()).isEqualTo("20.000");
		assertThat(i1.get("lines")).hasSize(2);
		assertThat(i1.get("lines").get(0).get("belowFloor").asBoolean()).isTrue();
		assertThat(i1.get("lines").get(1).get("belowFloor").asBoolean()).isFalse();

		JsonNode i2 = item(a2); // 1.00 percent, above the floor
		assertThat(i2.get("maxDiscountPct").asString()).isEqualTo("1.00");
		assertThat(i2.get("maxDiscountPerTon").asString()).isEqualTo("10.00");
		assertThat(i2.get("belowFloor").asBoolean()).isFalse();
		assertThat(i2.get("tonsIncomplete").asBoolean()).isTrue();
		// The largest discount is measured per line against the list price stored on the request.
		assertThat(item(a4).get("maxDiscountPerTon").asString()).isEqualTo("25.00");
		assertThat(item(a4).get("decidedByName").asString()).isEqualTo("The Boss");
	}

	@Test
	void paymentTermsAreNullWhenNeitherAdvanceNorBalanceIsSet() throws Exception {
		jdbc.update("update quote set advance_percent = null, balance_method = null where id = ?", UUID.fromString(q3));
		assertThat(item(a3).get("paymentTerms").isNull()).isTrue();
		jdbc.update("update quote set advance_percent = 0, balance_method = 'CAD_DP' where id = ?", UUID.fromString(q3));
		assertThat(item(a3).get("paymentTerms").asString()).isEqualTo("CAD");
		jdbc.update("update quote set advance_percent = 100, balance_method = null where id = ?", UUID.fromString(q3));
		assertThat(item(a3).get("paymentTerms").asString()).isEqualTo("%100 peşin");
	}

	@Test
	void customerHistoryHasWonTonsOfTheLastTwelveMonthsAndTheLastWonPricePerProductFamily() throws Exception {
		// Alpha: no history yet.
		assertThat(item(a1).get("customerWonTons12m").asString()).isEqualTo("0");
		assertThat(item(a1).get("customerWonTonsIncomplete").asBoolean()).isFalse();
		assertThat(item(a1).get("lines").get(0).get("lastWonPricePerTon").isNull()).isTrue();
		assertThat(item(a1).get("lines").get(0).get("lastWonAt").isNull()).isTrue();

		// Alpha won galvanized wire at 905 two months ago (12.5 t) and at 880 four months ago (7.5 t, tons incomplete),
		// and 14 months ago at 850 (not in the 12 months). Beta's win and a mesh win of Alpha must not leak in.
		won(alpha, "GALVANIZED_WIRE", "905.00", "12.5", false, now.atZone(java.time.ZoneId.of("Europe/Istanbul")).toLocalDate().minusMonths(2));
		won(alpha, "GALVANIZED_WIRE", "880.00", "7.5", true, now.atZone(java.time.ZoneId.of("Europe/Istanbul")).toLocalDate().minusMonths(4));
		won(alpha, "GALVANIZED_WIRE", "850.00", "30", false, now.atZone(java.time.ZoneId.of("Europe/Istanbul")).toLocalDate().minusMonths(14));
		won(beta, "GALVANIZED_WIRE", "700.00", "99", false, now.atZone(java.time.ZoneId.of("Europe/Istanbul")).toLocalDate().minusMonths(1));

		JsonNode i1 = item(a1);
		assertThat(i1.get("customerWonTons12m").asString()).isEqualTo("20.000");
		assertThat(i1.get("customerWonTonsIncomplete").asBoolean()).isTrue();
		JsonNode galvanized = i1.get("lines").get(0);
		assertThat(galvanized.get("productCategory").asString()).isEqualTo("GALVANIZED_WIRE");
		assertThat(galvanized.get("lastWonPricePerTon").asString()).isEqualTo("905.00");
		assertThat(galvanized.get("lastWonCurrency").asString()).isEqualTo("USD");
		assertThat(galvanized.get("lastWonAt").asString())
				.isEqualTo(now.atZone(java.time.ZoneId.of("Europe/Istanbul")).toLocalDate().minusMonths(2).toString());
		// Line 2 is a mesh line: Alpha never won mesh.
		assertThat(i1.get("lines").get(1).get("productCategory").asString()).isEqualTo("WELDED_MESH_PANEL");
		assertThat(i1.get("lines").get(1).get("lastWonPricePerTon").isNull()).isTrue();
		// Beta's own history is separate: 99 t, and the price is the 700 one.
		assertThat(item(a2).get("customerWonTons12m").asString()).isEqualTo("99.000");
		assertThat(item(a2).get("lines").get(0).get("lastWonPricePerTon").asString()).isEqualTo("700.00");
		// A win in another currency keeps its own currency; nothing is converted.
		assertThat(item(a4).get("customerWonTons12m").asString()).isEqualTo("0");
	}

	@Test
	void theWonPriceIsOnlyTakenFromWinsBeforeTheRequestAndNeverFromTheRequestsOwnQuote() throws Exception {
		java.time.LocalDate today = now.atZone(java.time.ZoneId.of("Europe/Istanbul")).toLocalDate();
		// A win after the request (a4 was asked 10 days ago) does not count as the "earlier" price ...
		won(sahin, "GALVANIZED_WIRE", "31000.00", "10", false, today.minusDays(3));
		assertThat(item(a4).get("lines").get(0).get("lastWonPricePerTon").isNull()).isTrue();
		// ... one before the request does.
		won(sahin, "GALVANIZED_WIRE", "29000.00", "10", false, today.minusDays(40));
		assertThat(item(a4).get("lines").get(0).get("lastWonPricePerTon").asString()).isEqualTo("29000.00");
		assertThat(item(a4).get("lines").get(0).get("lastWonCurrency").asString()).isEqualTo("USD");
		// The request's own quote, once won, is not "earlier".
		jdbc.update("update quote set status = 'WON', won_at = ?, won_total_tons = 30, won_tons_incomplete = false where id = ?",
				java.sql.Date.valueOf(today.minusDays(20)), UUID.fromString(q4));
		jdbc.update("update quote_line set won_quantity = quantity, won_price_per_ton = 30000 where quote_id = ?", UUID.fromString(q4));
		assertThat(item(a4).get("lines").get(0).get("lastWonPricePerTon").asString()).isEqualTo("29000.00");
	}

	/** A WON quote of the customer with one line of the category; the price is per ton in USD (the draft default). */
	private void won(String customerId, String category, String pricePerTon, String tons, boolean incomplete,
			java.time.LocalDate wonAt) throws Exception {
		String ownerToken = customerId.equals(gama) || customerId.equals(sahin) ? rep2Token : rep1Token;
		Map<String, Object> l = new LinkedHashMap<>(line("TON", "10", pricePerTon, null));
		l.put("productCategory", category);
		String id = createDraft(ownerToken, draft(customerId, l)).get("id").asString();
		jdbc.update("update quote set status = 'WON', won_at = ?, won_total_tons = ?::numeric, won_tons_incomplete = ?, "
				+ "sent_at = ?, valid_until = ?, validity_days = 7, inquiry_received_at = ? where id = ?",
				java.sql.Date.valueOf(wonAt), tons, incomplete, java.sql.Date.valueOf(wonAt.minusDays(5)),
				java.sql.Date.valueOf(wonAt.plusDays(2)), java.sql.Date.valueOf(wonAt.minusDays(6)), UUID.fromString(id));
		jdbc.update("update quote_line set won_quantity = quantity, won_tons = ?::numeric, won_price_per_ton = ?::numeric "
				+ "where quote_id = ?", tons, pricePerTon, UUID.fromString(id));
	}
}
