package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * docs/features/date-rules.md: hard blocks (400), the back-dating window setting and the soft warnings. "Today" is
 * Monday 2026-11-09; the inquiry of most test quotes is 2026-11-02 so that a back-dated sent date is possible.
 */
class DateRulesIntegrationTest extends AbstractQuoteIntegrationTest {

	private static JsonNode fields(JsonNode error) {
		return error.get("details").get("fields");
	}

	private static List<String> codes(JsonNode quote) {
		List<String> codes = new ArrayList<>();
		quote.get("warnings").forEach(w -> codes.add(w.get("code").asString()));
		return codes;
	}

	private static String message(JsonNode quote, String code) {
		for (JsonNode w : quote.get("warnings")) {
			if (code.equals(w.get("code").asString())) {
				return w.get("message").asString();
			}
		}
		return null;
	}

	private Map<String, Object> body(String customerId, String inquiry) {
		Map<String, Object> body = new LinkedHashMap<>(draft(customerId, line("TON", "10", "900", null)));
		if (inquiry != null) {
			body.put("inquiryReceivedAt", inquiry);
		}
		return body;
	}

	private String draftId(String customerId, String inquiry) throws Exception {
		return createDraft(rep1Token, body(customerId, inquiry)).get("id").asString();
	}

	/** A SENT quote with inquiry 2026-11-02, sent on the given day with the given validity. */
	private String sentOn(String customerId, String sentAt, int validityDays) throws Exception {
		String id = draftId(customerId, "2026-11-02");
		send(rep1Token, id, Map.of("sentAt", sentAt, "validityDays", validityDays));
		return id;
	}

	private Map<String, Object> contact(String outcome, String next, String contactedOn) {
		Map<String, Object> body = followUp(outcome, next);
		if (contactedOn != null) {
			body.put("contactedOn", contactedOn);
		}
		return body;
	}

	// ---------------------------------------------------------------- D2, D5: sent date order

	@Test
	void aQuoteCannotBeSentBeforeItsInquiryButTheSameDayIsFine() throws Exception {
		String customerId = customer(rep1Token, "D2 Co", "DE");
		String id = draftId(customerId, "2026-11-06");
		JsonNode bad = api(400, "POST", "/api/quotes/" + id + "/send", Map.of("sentAt", "2026-11-05", "validityDays", 10),
				rep1Token);
		assertThat(fields(bad).get("sentAt").asString())
				.isEqualTo("Gönderim tarihi, talep tarihinden (06.11.2026) önce olamaz.");
		JsonNode ok = send(rep1Token, id, Map.of("sentAt", "2026-11-06", "validityDays", 10));
		assertThat(ok.get("sentAt").asString()).isEqualTo("2026-11-06");
	}

	@Test
	void aRevisionCannotBeSentBeforeThePreviousRevision() throws Exception {
		String customerId = customer(rep1Token, "D5 Co", "DE");
		String id = sentOn(customerId, "2026-11-04", 10);
		Map<String, Object> revise = new LinkedHashMap<>(draft(customerId, line("TON", "10", "850", null)));
		revise.put("validityDays", 10);
		revise.put("sentAt", "2026-11-03");
		JsonNode bad = api(400, "POST", "/api/quotes/" + id + "/revise", revise, rep1Token);
		assertThat(fields(bad).get("sentAt").asString()).contains("önceki revizyonun").contains("04.11.2026");
		revise.put("sentAt", "2026-11-04");
		JsonNode ok = api(201, "POST", "/api/quotes/" + id + "/revise", revise, rep1Token);
		assertThat(ok.get("revisionNo").asInt()).isEqualTo(2);
		assertThat(ok.get("sentAt").asString()).isEqualTo("2026-11-04");
	}

	// ------------------------------------------------------------------ back-dating window setting

	@Test
	void theBackdatingWindowIsASettingBetweenOneAndTwentyOneDays() throws Exception {
		assertThat(api(200, "GET", "/api/quotes/defaults", null, rep1Token).get("maxBackdateDays").asInt()).isEqualTo(7);
		String customerId = customer(rep1Token, "Window Co", "DE");
		String id = draftId(customerId, "2026-10-28");
		Map<String, Object> eightDaysBack = Map.of("sentAt", "2026-11-01", "validityDays", 30);
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/send", eightDaysBack, rep1Token)).get("sentAt").asString())
				.isEqualTo("En fazla 7 gün öncesi olabilir.");

		api(403, "PUT", "/api/settings/quote.maxBackdateDays", Map.of("value", "14"), rep1Token);
		api(400, "PUT", "/api/settings/quote.maxBackdateDays", Map.of("value", "22"), managerToken);
		api(400, "PUT", "/api/settings/quote.maxBackdateDays", Map.of("value", "0"), managerToken);
		api(200, "PUT", "/api/settings/quote.maxBackdateDays", Map.of("value", "21"), managerToken);
		assertThat(api(200, "GET", "/api/quotes/defaults", null, rep1Token).get("maxBackdateDays").asInt()).isEqualTo(21);
		assertThat(send(rep1Token, id, eightDaysBack).get("sentAt").asString()).isEqualTo("2026-11-01");

		// The same window applies to the contact date of a follow-up.
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups",
				contact("NO_RESPONSE", "2026-11-12", "2026-10-30"), rep1Token)).get("contactedOn").asString())
				.isEqualTo("Görüşme tarihi gönderim tarihinden önce olamaz.");
		api(200, "PUT", "/api/settings/quote.maxBackdateDays", Map.of("value", "2"), managerToken);
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups",
				contact("NO_RESPONSE", "2026-11-12", "2026-11-05"), rep1Token)).get("contactedOn").asString())
				.isEqualTo("En fazla 2 gün öncesi olabilir.");
	}

	// ------------------------------------------------------------------------- D13, D14: contact date

	@Test
	void theContactDateDecidesWonAtAndIsChecked() throws Exception {
		String customerId = customer(rep1Token, "Contact Co", "DE");
		String id = sentOn(customerId, "2026-11-04", 10); // valid until 2026-11-14

		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", contact("NO_RESPONSE", "2026-11-12", "2026-11-10"),
				rep1Token)).get("contactedOn").asString()).isEqualTo("Gelecek bir tarih olamaz.");
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", contact("NO_RESPONSE", "2026-11-12", "2026-11-01"),
				rep1Token)).get("contactedOn").asString()).isEqualTo("En fazla 7 gün öncesi olabilir.");
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", contact("NO_RESPONSE", "2026-11-12", "2026-11-03"),
				rep1Token)).get("contactedOn").asString()).isEqualTo("Görüşme tarihi gönderim tarihinden önce olamaz.");

		JsonNode first = followUp(rep1Token, id, contact("NO_RESPONSE", "2026-11-12", "2026-11-07"));
		JsonNode logged = first.get("activities").get(first.get("activities").size() - 1);
		assertThat(logged.get("contactedOn").asString()).isEqualTo("2026-11-07");
		assertThat(fields(api(400, "POST", "/api/quotes/" + id + "/follow-ups", contact("NO_RESPONSE", "2026-11-12", "2026-11-06"),
				rep1Token)).get("contactedOn").asString()).contains("Önceki takip kaydından").contains("07.11.2026");

		JsonNode won = followUp(rep1Token, id, contact("ACCEPTED", null, "2026-11-08"));
		assertThat(won.get("wonAt").asString()).isEqualTo("2026-11-08");
		// The won report places the win in the day the customer decided, not the day it was logged.
		assertThat(report("2026-11-08", "2026-11-08").get("summary").get("won").get("count").asInt()).isEqualTo(1);
		assertThat(report("2026-11-09", "2026-11-09").get("summary").get("won").get("count").asInt()).isZero();
	}

	@Test
	void aBackdatedRejectionSetsMissedAtAndNoContactDateBehavesAsToday() throws Exception {
		String customerId = customer(rep1Token, "Reject Co", "DE");
		String lost = sentOn(customerId, "2026-11-04", 10);
		Map<String, Object> reject = contact("REJECTED", null, "2026-11-06");
		reject.put("lostReason", "PRICE");
		assertThat(followUp(rep1Token, lost, reject).get("missedAt").asString()).isEqualTo("2026-11-06");

		String today = sentOn(customerId, "2026-11-04", 10);
		JsonNode won = followUp(rep1Token, today, followUp("ACCEPTED", null));
		assertThat(won.get("wonAt").asString()).isEqualTo("2026-11-09");
		String contactedOn = null;
		for (JsonNode a : won.get("activities")) {
			if ("FOLLOW_UP".equals(a.get("type").asString())) {
				contactedOn = a.get("contactedOn").asString();
			}
		}
		assertThat(contactedOn).isEqualTo("2026-11-09");
	}

	private JsonNode report(String from, String to) throws Exception {
		return api(200, "GET", "/api/reports/won?from=" + from + "&to=" + to + "&granularity=DAY", null, managerToken);
	}

	// ----------------------------------------------------------------- D9, D11, D12: send warnings

	@Test
	void aWeekendFollowUpDateIsWarnedAboutButAccepted() throws Exception {
		String customerId = customer(rep1Token, "Weekend Co", "DE");
		String saturday = draftId(customerId, null);
		JsonNode sent = send(rep1Token, saturday, Map.of("nextFollowUpDate", "2026-11-14"));
		assertThat(codes(sent)).contains("FOLLOW_UP_WEEKEND");
		assertThat(message(sent, "FOLLOW_UP_WEEKEND")).isEqualTo("Seçilen takip tarihi hafta sonuna denk geliyor.");

		String friday = draftId(customerId, null);
		assertThat(codes(send(rep1Token, friday, Map.of("nextFollowUpDate", "2026-11-13")))).doesNotContain("FOLLOW_UP_WEEKEND");

		// A follow-up that picks a Sunday next date gets the same warning.
		JsonNode afterFollowUp = followUp(rep1Token, friday, followUp("NO_RESPONSE", "2026-11-15"));
		assertThat(codes(afterFollowUp)).contains("FOLLOW_UP_WEEKEND");
	}

	private Map<String, Object> cfrBody(String customerId, String freightValidUntil) {
		Map<String, Object> body = body(customerId, null);
		body.put("incoterm", "CFR");
		body.put("namedPlace", "Hamburg");
		body.put("freightValidUntil", freightValidUntil);
		return body;
	}

	@Test
	void freightValidityShorterThanThePriceValidityIsAWarningNotABlock() throws Exception {
		String customerId = customer(rep1Token, "Freight Co", "DE");
		// D12: a draft with a past freight date is saved with a warning.
		JsonNode past = createDraft(rep1Token, cfrBody(customerId, "2026-11-05"));
		assertThat(codes(past)).contains("FREIGHT_DATE_PAST");
		// D10: sending it is blocked, with the clearer text.
		assertThat(fields(api(400, "POST", "/api/quotes/" + past.get("id").asString() + "/send", Map.of(), rep1Token))
				.get("freightValidUntil").asString())
				.isEqualTo("Navlun geçerliliği gönderim tarihinden önce bitmiş. Navlunu güncelleyin.");

		// D11: freight ends before the quote validity (default 7 days: 2026-11-16).
		String id = createDraft(rep1Token, cfrBody(customerId, "2026-11-12")).get("id").asString();
		JsonNode sent = send(rep1Token, id, Map.of());
		assertThat(sent.get("validUntil").asString()).isEqualTo("2026-11-16");
		assertThat(codes(sent)).contains("FREIGHT_EXPIRES_BEFORE_VALIDITY").doesNotContain("FREIGHT_DATE_PAST");
		assertThat(message(sent, "FREIGHT_EXPIRES_BEFORE_VALIDITY")).contains("12.11.2026").contains("16.11.2026");

		String longFreight = createDraft(rep1Token, cfrBody(customerId, "2026-11-20")).get("id").asString();
		assertThat(codes(send(rep1Token, longFreight, Map.of()))).doesNotContain("FREIGHT_EXPIRES_BEFORE_VALIDITY");
	}

	// -------------------------------------------------------------------------------- D29: price list date

	@Test
	void theListCheckOfABackdatedSendUsesTheListValidOnTheSentDate() throws Exception {
		api(201, "POST", "/api/pricing/base",
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1000", "validFrom", "2026-11-09"),
				managerToken);
		String customerId = customer(rep1Token, "List Date Co", "DE");
		Map<String, Object> pricey = new LinkedHashMap<>(body(customerId, "2026-11-02"));
		pricey.put("lines", List.of(line("TON", "10", "1100", null)));

		String backdated = createDraft(rep1Token, pricey).get("id").asString();
		JsonNode a = send(rep1Token, backdated, Map.of("sentAt", "2026-11-05", "validityDays", 10));
		assertThat(a.get("lines").get(0).get("listCheckSkipped").asString()).isEqualTo("NO_PRICE_LIST"); // no list on 11-05

		String today = createDraft(rep1Token, pricey).get("id").asString();
		JsonNode b = send(rep1Token, today, Map.of());
		assertThat(b.get("lines").get(0).get("listCheckSkipped").isNull()).isTrue();
		assertThat(b.get("lines").get(0).get("listPricePerTon").asString()).isEqualTo("1000.00");
	}

	// ------------------------------------------------------------------ D17, D18, D19, D32, D33, D34, D35: order

	/** A WON quote with the default terms (30% advance, L/C at sight): inquiry 11-02, sent 11-04, won today (11-09). */
	private String wonQuote(String name) throws Exception {
		String id = sentOn(customer(rep1Token, name, "DE"), "2026-11-04", 10);
		followUp(rep1Token, id, followUp("ACCEPTED", null));
		return id;
	}

	private JsonNode order(String id, Map<String, Object> body) throws Exception {
		return api(200, "PATCH", "/api/quotes/" + id + "/order", body, rep1Token);
	}

	private JsonNode orderError(String id, Map<String, Object> body) throws Exception {
		return fields(api(400, "PATCH", "/api/quotes/" + id + "/order", body, rep1Token));
	}

	@Test
	void orderDatesHaveLowerLimitsAndSoftOrderWarnings() throws Exception {
		String id = wonQuote("Order Dates Co");
		assertThat(orderError(id, Map.of("piDate", "2026-11-01")).get("piDate").asString())
				.isEqualTo("Talep tarihinden (02.11.2026) önce olamaz.");
		assertThat(orderError(id, Map.of("advanceReceivedAt", "2025-11-08")).get("advanceReceivedAt").asString())
				.isEqualTo("En fazla 1 yıl öncesi olabilir.");
		assertThat(orderError(id, Map.of("lcReceivedAt", "2025-01-01")).get("lcReceivedAt").asString())
				.isEqualTo("En fazla 1 yıl öncesi olabilir.");
		order(id, Map.of("advanceReceivedAt", "2025-11-09")); // exactly 365 days back is still fine

		// Money on account: an advance before the inquiry, and a PI before the logged win, are warnings.
		JsonNode o = order(id, Map.of("piDate", "2026-11-05", "advanceReceivedAt", "2026-10-20"));
		assertThat(codes(o)).contains("PAYMENT_BEFORE_INQUIRY", "ORDER_DATE_BEFORE_WIN", "PAYMENT_BEFORE_PI");
		assertThat(o.get("warnings").toString()).contains("02.11.2026").contains("09.11.2026").contains("05.11.2026");

		// A clean order has none of them.
		String clean = wonQuote("Clean Order Co");
		JsonNode c = order(clean, Map.of("piDate", "2026-11-09", "advanceReceivedAt", "2026-11-09"));
		assertThat(codes(c)).doesNotContain("PAYMENT_BEFORE_INQUIRY", "ORDER_DATE_BEFORE_WIN", "PAYMENT_BEFORE_PI");
	}

	@Test
	void lcShipmentExpiryAndLoadingDatesAreChecked() throws Exception {
		String id = wonQuote("Lc Co");
		assertThat(orderError(id, Map.of("lcReceivedAt", "2026-11-08", "lcLatestShipmentDate", "2026-11-07"))
				.get("lcLatestShipmentDate").asString()).isEqualTo("Son yükleme tarihi akreditif tarihinden önce olamaz.");
		assertThat(orderError(id, Map.of("lcReceivedAt", "2026-11-08", "lcLatestShipmentDate", "2026-12-10",
				"lcExpiryDate", "2026-12-01")).get("lcExpiryDate").asString())
				.isEqualTo("Akreditif geçerlilik tarihi son yükleme tarihinden önce olamaz.");

		JsonNode o = order(id, Map.of("lcReceivedAt", "2026-11-08", "lcLatestShipmentDate", "2026-12-20", "lcExpiryDate",
				"2026-12-30", "advanceReceivedAt", "2026-11-08", "piDate", "2026-11-09"));
		assertThat(codes(o)).contains("LC_EXPIRY_TOO_CLOSE");
		assertThat(o.get("order").get("lcLatestShipmentDate").asString()).isEqualTo("2026-12-20");
		assertThat(o.get("order").get("lcExpiryDate").asString()).isEqualTo("2026-12-30");
		assertThat(o.get("order").get("orderStatus").asString()).isEqualTo("CONFIRMED");

		// D33: loading before the confirmation date (2026-11-08) is blocked; after the L/C shipment date it is a warning.
		assertThat(orderError(id, Map.of("plannedLoadingDate", "2026-11-07")).get("plannedLoadingDate").asString())
				.isEqualTo("Planlanan yükleme tarihi sipariş onay tarihinden önce olamaz.");
		JsonNode late = order(id, Map.of("plannedLoadingDate", "2026-12-25"));
		assertThat(codes(late)).contains("LOADING_AFTER_LC_SHIPMENT");
		assertThat(late.get("order").get("plannedLoadingDate").asString()).isEqualTo("2026-12-25");
		JsonNode fine = order(id, Map.of("plannedLoadingDate", "2026-12-10"));
		assertThat(codes(fine)).doesNotContain("LOADING_AFTER_LC_SHIPMENT");
	}

	@Test
	void anApproachingOrPassedLcShipmentDateIsFlagged() throws Exception {
		String soon = wonQuote("Lc Soon Co");
		JsonNode o = order(soon, Map.of("lcReceivedAt", "2026-11-08", "lcLatestShipmentDate", "2026-11-15", "lcExpiryDate",
				"2026-12-30"));
		assertThat(codes(o)).contains("LC_SHIPMENT_DEADLINE");
		assertThat(o.get("warnings").toString()).contains("Akreditif son yükleme tarihine 6 gün kaldı.");

		String far = wonQuote("Lc Far Co");
		assertThat(codes(order(far, Map.of("lcReceivedAt", "2026-11-08", "lcLatestShipmentDate", "2026-12-20",
				"lcExpiryDate", "2027-01-30")))).doesNotContain("LC_SHIPMENT_DEADLINE");

		String passed = wonQuote("Lc Passed Co");
		order(passed, Map.of("lcReceivedAt", "2026-11-01", "lcLatestShipmentDate", "2026-11-05", "lcExpiryDate", "2026-12-30"));
		JsonNode p = api(200, "GET", "/api/quotes/" + passed, null, rep1Token);
		assertThat(p.get("warnings").toString()).contains("Akreditif son yükleme tarihi geçti.");
	}

	@Test
	void aProformaThatOutlivedItsValidityWithoutAPaymentIsFlagged() throws Exception {
		String id = wonQuote("Pi Expired Co");
		JsonNode a = order(id, Map.of("piDate", "2026-11-02")); // valid 7 days: until 2026-11-09 (today is not past it)
		assertThat(codes(a)).doesNotContain("PI_EXPIRED");
		advanceDays(1); // 2026-11-10 > 2026-11-09, no advance and no L/C yet
		assertThat(codes(api(200, "GET", "/api/quotes/" + id, null, rep1Token))).contains("PI_EXPIRED");
		assertThat(fields(api(400, "PATCH", "/api/quotes/" + id + "/order", Map.of("piValidUntil", "2026-11-01"), rep1Token))
				.get("piValidUntil").asString()).isEqualTo("Proforma tarihinden önce olamaz.");
		JsonNode extended = order(id, Map.of("piValidUntil", "2026-11-20"));
		assertThat(extended.get("order").get("piValidUntil").asString()).isEqualTo("2026-11-20");
		assertThat(codes(extended)).doesNotContain("PI_EXPIRED");
	}

	// ------------------------------------------------------------ D24, D25, D26, D27, D28, D30: other modules

	@Test
	void leadFollowUpHasAnUpperLimit() throws Exception {
		Map<String, Object> lead = new LinkedHashMap<>();
		lead.put("companyName", "Far Lead Co");
		lead.put("countryCode", "DE");
		lead.put("source", "FAIR");
		lead.put("contactName", "Anna");
		lead.put("contactEmail", "anna@example.com");
		lead.put("productInterest", "Welded mesh panels");
		lead.put("sourceDetail", "Fair Verona 2026");
		lead.put("nextFollowUpDate", "2027-11-10");
		assertThat(fields(api(400, "POST", "/api/leads", lead, rep1Token)).get("nextFollowUpDate").asString())
				.isEqualTo("En fazla 1 yıl sonrası olabilir.");
		lead.put("nextFollowUpDate", "2027-11-09");
		api(201, "POST", "/api/leads", lead, rep1Token);
		lead.put("nextFollowUpDate", "2026-11-08");
		assertThat(fields(api(400, "POST", "/api/leads", lead, rep1Token)).get("nextFollowUpDate").asString())
				.isEqualTo("Geçmiş bir tarih olamaz.");
	}

	@Test
	void targetMonthsAreLimitedAndPastMonthsAreWarned() throws Exception {
		String rep = rep1.getId().toString();
		assertThat(fields(api(400, "PUT", "/api/targets/" + rep + "/2023-12", Map.of("tons", "20"), managerToken)).get("month")
				.asString()).isEqualTo("Hedef ayı 2024 ile 2027 arasında olmalıdır.");
		api(400, "PUT", "/api/targets/" + rep + "/2028-01", Map.of("tons", "20"), managerToken);
		JsonNode past = api(200, "PUT", "/api/targets/" + rep + "/2026-10", Map.of("tons", "20"), managerToken);
		assertThat(past.get("warnings").get(0).get("code").asString()).isEqualTo("TARGET_PAST_MONTH");
		assertThat(api(200, "PUT", "/api/targets/" + rep + "/2026-11", Map.of("tons", "20"), managerToken).get("warnings"))
				.isEmpty();
		assertThat(api(200, "PUT", "/api/targets/" + rep + "/2027-12", Map.of("tons", "20"), managerToken).get("warnings"))
				.isEmpty();
	}

	@Test
	void priceValidFromIsLimitedAndBackdatedPricesAreWarned() throws Exception {
		Map<String, Object> far = Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1000",
				"validFrom", "2027-11-10");
		assertThat(fields(api(400, "POST", "/api/pricing/base", far, managerToken)).get("validFrom").asString())
				.isEqualTo("En fazla 1 yıl sonrası olabilir.");
		JsonNode past = api(201, "POST", "/api/pricing/base", Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD",
				"basePricePerTon", "1000", "validFrom", "2026-11-01"), managerToken);
		assertThat(past.get("warnings").get(0).get("code").asString()).isEqualTo("PRICE_BACKDATED");
		JsonNode now = api(201, "POST", "/api/pricing/base", Map.of("productCategory", "GALVANIZED_WIRE", "currency", "EUR",
				"basePricePerTon", "900"), managerToken);
		assertThat(now.get("warnings")).isEmpty();
		JsonNode extra = api(201, "POST", "/api/pricing/extras", Map.of("currency", "USD", "type", "OTHER", "amountPerTon", "5",
				"validFrom", "2026-10-01"), managerToken);
		assertThat(extra.get("warnings").get(0).get("code").asString()).isEqualTo("PRICE_BACKDATED");
		api(400, "POST", "/api/pricing/extras", Map.of("currency", "USD", "type", "OTHER", "amountPerTon", "5", "validFrom",
				"2028-01-01"), managerToken);
		// Listing carries no warnings.
		assertThat(api(200, "GET", "/api/pricing/base", null, rep1Token).get(0).get("warnings")).isEmpty();
	}

	@Test
	void aTradeMeasureWithAPassedExpectedDateIsWarnedAbout() throws Exception {
		Map<String, Object> measure = new LinkedHashMap<>(Map.of("name", "Duty A", "type", "ANTI_DUMPING", "scopeCountries",
				List.of("DE"), "status", "PROVISIONAL", "expectedDate", "2026-11-01"));
		JsonNode created = api(201, "POST", "/api/trade-measures", measure, managerToken);
		assertThat(created.get("warnings").get(0).get("code").asString()).isEqualTo("TRADE_DATE_PASSED");
		measure.put("expectedDate", "2026-11-20");
		assertThat(api(200, "PUT", "/api/trade-measures/" + created.get("id").asString(), measure, managerToken).get("warnings"))
				.isEmpty();
		measure.put("status", "DEFINITIVE");
		measure.put("expectedDate", "2026-11-01");
		assertThat(api(200, "PUT", "/api/trade-measures/" + created.get("id").asString(), measure, managerToken).get("warnings"))
				.isEmpty();
	}

	@Test
	void reportRangesHaveClearMessagesAndAFiveYearMaximum() throws Exception {
		assertThat(fields(api(400, "GET", "/api/reports/won?from=2026-11-10&to=2026-11-09", null, managerToken)).get("from")
				.asString()).isEqualTo("Başlangıç tarihi bitiş tarihinden sonra olamaz.");
		assertThat(fields(api(400, "GET", "/api/reports/won?from=2025-01-01&to=2026-11-09&granularity=DAY", null, managerToken))
				.get("to").asString()).isEqualTo("Günlük raporda en fazla 366 gün seçilebilir.");
		assertThat(fields(api(400, "GET", "/api/reports/won?from=2020-01-01&to=2026-11-09&granularity=MONTH", null, managerToken))
				.get("to").asString()).isEqualTo("En fazla 5 yıllık dönem seçilebilir.");
		api(200, "GET", "/api/reports/won?from=2021-11-09&to=2026-11-09&granularity=MONTH", null, managerToken);
		assertThat(fields(api(400, "GET", "/api/quotes/summary?from=2020-01-01&to=2026-11-09", null, managerToken)).get("to")
				.asString()).isEqualTo("En fazla 5 yıllık dönem seçilebilir.");
		assertThat(fields(api(400, "GET", "/api/quotes/summary?from=2026-11-10&to=2026-11-09", null, managerToken)).get("from")
				.asString()).isEqualTo("Başlangıç tarihi bitiş tarihinden sonra olamaz.");
		assertThat(fields(api(400, "GET", "/api/quotes/team?sentFrom=2026-11-10&sentTo=2026-11-09", null, managerToken))
				.get("sentFrom").asString()).isEqualTo("Başlangıç tarihi bitiş tarihinden sonra olamaz.");
	}
}
