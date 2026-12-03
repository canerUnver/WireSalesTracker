package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * F4: price list (base + extras), floor check on lines, the approval block on send/revise and the approval workflow.
 * Fixture: GALVANIZED_WIRE USD base 1000/t; extra +50 for zinc 60-100 gsm, so a 60 gsm line lists at 1050 and the
 * floor (3%) is 1018.50.
 */
class PriceListIntegrationTest extends AbstractQuoteIntegrationTest {

	String customerId;

	@BeforeEach
	void priceList() throws Exception {
		api(201, "POST", "/api/pricing/base",
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1000"), managerToken);
		Map<String, Object> extra = new LinkedHashMap<>();
		extra.put("productCategory", "GALVANIZED_WIRE");
		extra.put("currency", "USD");
		extra.put("type", "ZINC_CLASS");
		extra.put("zincGsmMin", 60);
		extra.put("zincGsmMax", 100);
		extra.put("amountPerTon", "50");
		api(201, "POST", "/api/pricing/extras", extra, managerToken);
		customerId = customer(rep1Token, "Floor Co", "DE");
	}

	private Map<String, Object> zincLine(String unit, String qty, String price, String weight) {
		Map<String, Object> l = line(unit, qty, price, weight);
		l.put("zincGsm", 60);
		return l;
	}

	private String draftId(String token, String customer, Map<String, Object> body) throws Exception {
		return createDraft(token, body).get("id").asString();
	}

	private Map<String, Object> approvalBody() {
		return Map.of("reason", "Competitor offers less", "competitorInfo", "Chinese mill, 990 CFR");
	}

	@Test
	void pricingIsReadableByEveryoneButEditableByTheManagerOnly() throws Exception {
		assertThat(api(200, "GET", "/api/pricing/base", null, rep1Token)).hasSize(1);
		assertThat(api(200, "GET", "/api/pricing/extras", null, rep1Token)).hasSize(1);
		api(403, "POST", "/api/pricing/base",
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "1100"), rep1Token);
		api(403, "POST", "/api/pricing/extras", Map.of("currency", "USD", "type", "OTHER", "amountPerTon", "5"), rep1Token);
		api(400, "POST", "/api/pricing/base",
				Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD", "basePricePerTon", "0"), managerToken);
		// Same category, currency and date twice is a conflict; history rows and a future row are kept.
		assertThat(api(409, "POST", "/api/pricing/base", Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD",
				"basePricePerTon", "1100"), managerToken).get("code").asString()).isEqualTo("DUPLICATE_PRICE");
		api(201, "POST", "/api/pricing/base", Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD",
				"basePricePerTon", "1100", "validFrom", "2026-12-01"), managerToken);
		JsonNode bases = api(200, "GET", "/api/pricing/base", null, rep1Token);
		assertThat(bases).hasSize(2);
		assertThat(bases.get(0).get("current").asBoolean()).isFalse(); // the future row
		assertThat(bases.get(1).get("current").asBoolean()).isTrue();
	}

	@Test
	void lineCheckComputesListFloorAndDiscountInTonKgAndRollUnits() throws Exception {
		JsonNode d = createDraft(rep1Token, draft(customerId, zincLine("TON", "10", "1000", null),
				zincLine("KG", "5000", "1.02", null), zincLine("ROLL", "100", "25.50", "25"), zincLine("ROLL", "10", "30", null)));
		JsonNode ton = d.get("lines").get(0);
		assertThat(ton.get("pricePerTon").asString()).isEqualTo("1000.00");
		assertThat(ton.get("listPricePerTon").asString()).isEqualTo("1050.00");
		assertThat(ton.get("floorPricePerTon").asString()).isEqualTo("1018.50");
		assertThat(ton.get("discountPct").asString()).isEqualTo("4.76");
		assertThat(ton.get("belowFloor").asBoolean()).isTrue();
		assertThat(ton.get("listCheckSkipped").isNull()).isTrue();
		JsonNode kg = d.get("lines").get(1);
		assertThat(kg.get("pricePerTon").asString()).isEqualTo("1020.00");
		assertThat(kg.get("belowFloor").asBoolean()).isFalse();
		JsonNode roll = d.get("lines").get(2);
		assertThat(roll.get("pricePerTon").asString()).isEqualTo("1020.00"); // 25.50 / 0.025 t
		assertThat(roll.get("belowFloor").asBoolean()).isFalse();
		JsonNode noWeight = d.get("lines").get(3);
		assertThat(noWeight.get("listCheckSkipped").asString()).isEqualTo("UNKNOWN_WEIGHT");
		assertThat(noWeight.get("belowFloor").asBoolean()).isFalse();
	}

	@Test
	void extrasMatchOnTheirConditionsOnly() throws Exception {
		JsonNode plain = createDraft(rep1Token, draft(customerId, line("TON", "10", "1000", null))).get("lines").get(0);
		assertThat(plain.get("listPricePerTon").asString()).isEqualTo("1000.00"); // no zinc: the zinc extra does not match
		assertThat(plain.get("belowFloor").asBoolean()).isFalse(); // 1000 is above the 970 floor
		// An inactive extra is ignored.
		String extraId = api(200, "GET", "/api/pricing/extras", null, managerToken).get(0).get("id").asString();
		Map<String, Object> off = new LinkedHashMap<>();
		off.put("productCategory", "GALVANIZED_WIRE");
		off.put("currency", "USD");
		off.put("type", "ZINC_CLASS");
		off.put("zincGsmMin", 60);
		off.put("zincGsmMax", 100);
		off.put("amountPerTon", "50");
		off.put("active", false);
		api(200, "PUT", "/api/pricing/extras/" + extraId, off, managerToken);
		JsonNode zinc = createDraft(rep1Token, draft(customerId, zincLine("TON", "10", "1000", null))).get("lines").get(0);
		assertThat(zinc.get("listPricePerTon").asString()).isEqualTo("1000.00");
	}

	@Test
	void repCannotSendBelowTheFloorWithoutAnApprovedRequest() throws Exception {
		String id = draftId(rep1Token, customerId, draft(customerId, zincLine("TON", "10", "1000", null)));
		JsonNode error = api(409, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token);
		assertThat(error.get("code").asString()).isEqualTo("PRICE_APPROVAL_REQUIRED");
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("status").asString()).isEqualTo("DRAFT");

		JsonNode req = api(201, "POST", "/api/quotes/" + id + "/price-approval", approvalBody(), rep1Token);
		assertThat(req.get("status").asString()).isEqualTo("PENDING");
		assertThat(req.get("lines")).hasSize(1);
		assertThat(req.get("lines").get(0).get("pricePerTon").asString()).isEqualTo("1000.00");
		// Still blocked while pending; a second request is a conflict.
		api(409, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token);
		assertThat(api(409, "POST", "/api/quotes/" + id + "/price-approval", approvalBody(), rep1Token).get("code").asString())
				.isEqualTo("APPROVAL_PENDING");

		String approvalId = req.get("id").asString();
		api(403, "POST", "/api/price-approvals/" + approvalId + "/approve", Map.of(), rep1Token);
		assertThat(api(200, "POST", "/api/price-approvals/" + approvalId + "/approve", Map.of("note", "ok"), managerToken)
				.get("status").asString()).isEqualTo("APPROVED");
		api(409, "POST", "/api/price-approvals/" + approvalId + "/approve", Map.of(), managerToken);

		JsonNode sent = send(rep1Token, id, Map.of());
		assertThat(sent.get("status").asString()).isEqualTo("SENT");
		JsonNode l = sent.get("lines").get(0);
		assertThat(l.get("belowFloor").asBoolean()).isTrue();
		assertThat(l.get("floorApproval").asString()).isEqualTo("APPROVED");
		List<String> notes = sent.get("activities").valueStream().map(a -> a.get("note").asString()).toList();
		assertThat(notes).anyMatch(n -> n.startsWith("Fiyat onayı istendi")).anyMatch(n -> n.startsWith("Fiyat onayı: APPROVED"));
	}

	@Test
	void anApprovalDoesNotCoverALowerPriceAndARejectionNeedsANote() throws Exception {
		String id = draftId(rep1Token, customerId, draft(customerId, zincLine("TON", "10", "1000", null)));
		String approvalId = api(201, "POST", "/api/quotes/" + id + "/price-approval", approvalBody(), rep1Token).get("id").asString();
		api(400, "POST", "/api/price-approvals/" + approvalId + "/reject", Map.of(), managerToken);
		assertThat(api(200, "POST", "/api/price-approvals/" + approvalId + "/reject", Map.of("note", "Too low"), managerToken)
				.get("status").asString()).isEqualTo("REJECTED");
		api(409, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token);

		// New request, approved at 1000; lowering the price to 990 is no longer covered.
		String second = api(201, "POST", "/api/quotes/" + id + "/price-approval", approvalBody(), rep1Token).get("id").asString();
		api(200, "POST", "/api/price-approvals/" + second + "/approve", Map.of(), managerToken);
		Map<String, Object> cheaper = draft(customerId, zincLine("TON", "10", "990", null));
		cheaper.put("version", api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("version").asInt());
		api(200, "PUT", "/api/quotes/" + id, cheaper, rep1Token);
		api(409, "POST", "/api/quotes/" + id + "/send", Map.of(), rep1Token);
	}

	@Test
	void requestIsRejectedWhenNothingIsBelowTheFloorAndForAManager() throws Exception {
		String ok = draftId(rep1Token, customerId, draft(customerId, zincLine("TON", "10", "1040", null)));
		assertThat(api(400, "POST", "/api/quotes/" + ok + "/price-approval", approvalBody(), rep1Token).get("code").asString())
				.isEqualTo("NO_APPROVAL_NEEDED");
		api(400, "POST", "/api/quotes/" + ok + "/price-approval", Map.of(), rep1Token); // reason required
		String mgrCustomer = customer(managerToken, "Boss Co", "DE");
		String mgrQuote = draftId(managerToken, mgrCustomer, draft(mgrCustomer, zincLine("TON", "10", "900", null)));
		assertThat(api(400, "POST", "/api/quotes/" + mgrQuote + "/price-approval", approvalBody(), managerToken).get("code")
				.asString()).isEqualTo("NO_APPROVAL_NEEDED");
		// Another rep's quote is invisible.
		api(404, "POST", "/api/quotes/" + ok + "/price-approval", approvalBody(), rep2Token);
	}

	@Test
	void managersOwnQuotesNeedNoApproval() throws Exception {
		String mgrCustomer = customer(managerToken, "Boss Co", "DE");
		String id = draftId(managerToken, mgrCustomer, draft(mgrCustomer, zincLine("TON", "10", "900", null)));
		JsonNode sent = send(managerToken, id, Map.of());
		assertThat(sent.get("lines").get(0).get("belowFloor").asBoolean()).isTrue();
		assertThat(sent.get("lines").get(0).get("floorApproval").asString()).isEqualTo("NOT_REQUIRED");
	}

	@Test
	void theCheckIsSkippedForFreightIncludedIncoterms() throws Exception {
		Map<String, Object> body = draftWith(customerId, "incoterm", "CIF", zincLine("TON", "10", "800", null));
		JsonNode d = createDraft(rep1Token, body);
		JsonNode l = d.get("lines").get(0);
		assertThat(l.get("listCheckSkipped").asString()).isEqualTo("FREIGHT_INCLUDED");
		assertThat(l.get("belowFloor").asBoolean()).isFalse();
		assertThat(l.get("listPricePerTon").isNull()).isTrue();
		assertThat(send(rep1Token, d.get("id").asString(), Map.of()).get("status").asString()).isEqualTo("SENT");
	}

	@Test
	void reviseBelowTheFloorIsBlockedUnlessAnApprovalCoversTheProposedPrice() throws Exception {
		String id = draftId(rep1Token, customerId, draft(customerId, zincLine("TON", "10", "1040", null)));
		send(rep1Token, id, Map.of());
		Map<String, Object> revision = new LinkedHashMap<>(draft(customerId, zincLine("TON", "10", "1000", null)));
		assertThat(api(409, "POST", "/api/quotes/" + id + "/revise", revision, rep1Token).get("code").asString())
				.isEqualTo("PRICE_APPROVAL_REQUIRED");

		String lineId = api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("lines").get(0).get("id").asString();
		Map<String, Object> request = new LinkedHashMap<>(approvalBody());
		request.put("proposedPrices", List.of(Map.of("quoteLineId", lineId, "unitPrice", "1000")));
		JsonNode req = api(201, "POST", "/api/quotes/" + id + "/price-approval", request, rep1Token);
		assertThat(req.get("lines").get(0).get("pricePerTon").asString()).isEqualTo("1000.00");
		api(200, "POST", "/api/price-approvals/" + req.get("id").asString() + "/approve", Map.of(), managerToken);

		JsonNode r2 = api(201, "POST", "/api/quotes/" + id + "/revise", revision, rep1Token);
		assertThat(r2.get("revisionNo").asInt()).isEqualTo(2);
		assertThat(r2.get("lines").get(0).get("floorApproval").asString()).isEqualTo("APPROVED");
	}

	@Test
	void approvalListsAreScopedAndFilterable() throws Exception {
		String id = draftId(rep1Token, customerId, draft(customerId, zincLine("TON", "10", "1000", null)));
		api(201, "POST", "/api/quotes/" + id + "/price-approval", approvalBody(), rep1Token);
		String other = customer(rep2Token, "Other Co", "FR");
		String id2 = draftId(rep2Token, other, draft(other, zincLine("TON", "10", "1000", null)));
		api(201, "POST", "/api/quotes/" + id2 + "/price-approval", approvalBody(), rep2Token);

		assertThat(api(200, "GET", "/api/price-approvals", null, rep1Token).get("items")).hasSize(1);
		JsonNode all = api(200, "GET", "/api/price-approvals", null, managerToken);
		assertThat(all.get("items")).hasSize(2);
		assertThat(all.get("totalItems").asLong()).isEqualTo(2);
		assertThat(api(200, "GET", "/api/price-approvals?size=1&page=1", null, managerToken).get("items")).hasSize(1);
		assertThat(api(200, "GET", "/api/price-approvals?quoteId=" + id, null, managerToken).get("items")).hasSize(1);
		assertThat(api(200, "GET", "/api/price-approvals?quoteId=" + id, null, rep2Token).get("items")).isEmpty();
		assertThat(api(200, "GET", "/api/price-approvals?status=APPROVED", null, managerToken).get("items")).isEmpty();
		assertThat(api(200, "GET", "/api/price-approvals?status=PENDING", null, managerToken).get("items")).hasSize(2);
	}

	@Test
	void priceListChangedIsSetWhenTheListBecameValidAfterTheQuoteWasCreated() throws Exception {
		String id = draftId(rep1Token, customerId, draft(customerId, zincLine("TON", "10", "1100", null)));
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("priceListChanged").asBoolean()).isFalse();
		advanceDays(1);
		api(201, "POST", "/api/pricing/base", Map.of("productCategory", "GALVANIZED_WIRE", "currency", "USD",
				"basePricePerTon", "1020", "validFrom", LocalDate.of(2026, 11, 10).toString()), managerToken);
		assertThat(api(200, "GET", "/api/quotes/" + id, null, rep1Token).get("priceListChanged").asBoolean()).isTrue();
		JsonNode sent = send(rep1Token, id, Map.of());
		assertThat(sent.get("priceListChanged").asBoolean()).isTrue();
	}

	@Test
	void pricingSettingsAreEditableAndValidated() throws Exception {
		api(200, "PUT", "/api/settings/pricing.repMaxDiscountPct", Map.of("value", "5"), managerToken);
		JsonNode l = createDraft(rep1Token, draft(customerId, zincLine("TON", "10", "1000", null))).get("lines").get(0);
		assertThat(l.get("floorPricePerTon").asString()).isEqualTo("997.50");
		assertThat(l.get("belowFloor").asBoolean()).isFalse();
		api(400, "PUT", "/api/settings/pricing.repMaxDiscountPct", Map.of("value", "abc"), managerToken);
		api(400, "PUT", "/api/settings/pricing.spreadFlagPct", Map.of("value", "101"), managerToken);
	}
}
