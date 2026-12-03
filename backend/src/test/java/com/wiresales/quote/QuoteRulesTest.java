package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.quote.QuoteDtos.LineRequest;
import com.wiresales.quote.QuoteDtos.QuoteRequest;
import com.wiresales.quote.QuoteEnums.BalanceMethod;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.Unit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class QuoteRulesTest {

	private static LineRequest line(Unit unit, String qty, String price) {
		return new LineRequest(ProductCategory.GALVANIZED_WIRE, null, null, null, null, null, "BWG 18", unit,
				new BigDecimal(qty), new BigDecimal(price), null);
	}

	private static QuoteRequest draft(Currency currency, Incoterm incoterm, LocalDate freightValidUntil,
			Integer advance, BalanceMethod balance, Integer leadMin, Integer leadMax, List<LineRequest> lines) {
		return new QuoteRequest(UUID.randomUUID(), currency, incoterm, "Izmir", freightValidUntil, advance, balance, null,
				leadMin, leadMax, null, lines, null, null, null, null, null);
	}

	private static Violations validateDraft(QuoteRequest r) {
		Violations v = new Violations();
		QuoteRules.validateDraft(r, v);
		return v;
	}

	@Test
	void freightValidityOnlyOnFreightIncludedTerms() {
		LocalDate d = LocalDate.of(2026, 12, 1);
		for (Incoterm t : new Incoterm[] { Incoterm.EXW, Incoterm.FCA, Incoterm.FOB }) {
			assertThat(validateDraft(draft(Currency.USD, t, d, null, null, null, null, List.of())).fields())
					.containsKey("freightValidUntil");
		}
		for (Incoterm t : new Incoterm[] { Incoterm.CFR, Incoterm.CIF, Incoterm.CPT, Incoterm.CIP, Incoterm.DAP,
				Incoterm.DPU, Incoterm.DDP }) {
			assertThat(validateDraft(draft(Currency.USD, t, d, null, null, null, null, List.of())).isEmpty()).as(t.name())
					.isTrue();
		}
	}

	@Test
	void paymentTermConsistency() {
		assertThat(validateDraft(draft(null, null, null, 100, BalanceMethod.DA, null, null, List.of())).fields())
				.containsKey("balanceMethod");
		assertThat(validateDraft(draft(null, null, null, 100, null, null, null, List.of())).isEmpty()).isTrue();
		assertThat(validateDraft(draft(null, null, null, 101, null, null, null, List.of())).fields())
				.containsKey("advancePercent");
		assertThat(validateDraft(draft(null, null, null, 30, BalanceMethod.LC_AT_SIGHT, null, null, List.of())).isEmpty())
				.isTrue();
	}

	@Test
	void leadTimeRange() {
		assertThat(validateDraft(draft(null, null, null, null, null, 6, 4, List.of())).fields())
				.containsKey("leadTimeWeeksMin");
		assertThat(validateDraft(draft(null, null, null, null, null, 0, 4, List.of())).isEmpty()).isFalse();
		assertThat(validateDraft(draft(null, null, null, null, null, 4, 53, List.of())).isEmpty()).isFalse();
		assertThat(validateDraft(draft(null, null, null, null, null, 4, 4, List.of())).isEmpty()).isTrue();
	}

	@Test
	void lineLimitsAreReportedWithTheLineIndex() {
		Violations v = validateDraft(draft(Currency.USD, Incoterm.FOB, null, null, null, null, null,
				List.of(line(Unit.TON, "10", "100"), line(Unit.KG, "10", "150"), line(Unit.ROLL, "1.5", "10"))));
		assertThat(v.fields()).containsKeys("lines[1].unitPrice", "lines[2].quantity").doesNotContainKey("lines[0].quantity");
	}

	@Test
	void structuredSpecFieldsHaveRanges() {
		LineRequest bad = new LineRequest(ProductCategory.GALVANIZED_WIRE, null, new BigDecimal("20.01"), 1001, null, null,
				null, Unit.TON, BigDecimal.ONE, BigDecimal.TEN, null);
		Violations v = validateDraft(draft(Currency.USD, null, null, null, null, null, null, List.of(bad)));
		assertThat(v.fields()).containsKeys("lines[0].diameterMm", "lines[0].zincGsm");
	}

	@Test
	void unitWeightIsIgnoredForTonAndKgButCheckedForRolls() {
		LineRequest tonWithJunk = new LineRequest(ProductCategory.GALVANIZED_WIRE, null, null, null, null, null, "x",
				Unit.TON, BigDecimal.ONE, BigDecimal.TEN, new BigDecimal("999999"));
		assertThat(validateDraft(draft(Currency.USD, null, null, null, null, null, null, List.of(tonWithJunk))).isEmpty())
				.isTrue();
		LineRequest rollWithJunk = new LineRequest(ProductCategory.WELDED_FENCE_ROLL, null, null, null, null, null, "x",
				Unit.ROLL, BigDecimal.ONE, BigDecimal.TEN, new BigDecimal("5001"));
		assertThat(validateDraft(draft(Currency.USD, null, null, null, null, null, null, List.of(rollWithJunk))).fields())
				.containsKey("lines[0].unitWeightKg");
	}

	// ------------------------------------------------------------- DRAFT to SENT

	private static Quote completeQuote() {
		Quote q = new Quote("Q-2026-00001", UUID.randomUUID(), UUID.randomUUID(), java.time.Instant.EPOCH);
		q.currency = Currency.USD;
		q.setIncoterm(Incoterm.FOB);
		q.namedPlace = "Izmir";
		q.advancePercent = 30;
		q.balanceMethod = BalanceMethod.LC_AT_SIGHT;
		q.leadTimeWeeksMin = 4;
		q.leadTimeWeeksMax = 6;
		QuoteLine l = new QuoteLine(q, 1);
		l.productCategory = ProductCategory.GALVANIZED_WIRE;
		l.specification = "BWG 18";
		l.unit = Unit.TON;
		l.quantity = new BigDecimal("24.5");
		l.unitPrice = new BigDecimal("900");
		q.lines.add(l);
		return q;
	}

	private static Violations validateForSend(Quote q, String country) {
		Violations v = new Violations();
		QuoteRules.validateForSend(q, country, v);
		return v;
	}

	@Test
	void aCompleteQuoteCanBeSent() {
		assertThat(validateForSend(completeQuote(), "DE").isEmpty()).isTrue();
	}

	@Test
	void sendNeedsLinesAndSpecification() {
		Quote none = completeQuote();
		none.lines.clear();
		assertThat(validateForSend(none, "DE").fields()).containsKey("lines");

		Quote noSpec = completeQuote();
		noSpec.lines.get(0).specification = " ";
		assertThat(validateForSend(noSpec, "DE").fields()).containsKey("lines[0].specification");

		// Any structured field replaces the free text.
		noSpec.lines.get(0).zincGsm = 60;
		assertThat(validateForSend(noSpec, "DE").isEmpty()).isTrue();

		// Coating alone is not a structured spec field.
		Quote coatingOnly = completeQuote();
		coatingOnly.lines.get(0).specification = null;
		coatingOnly.lines.get(0).coating = QuoteEnums.Coating.PVC;
		assertThat(validateForSend(coatingOnly, "DE").fields()).containsKey("lines[0].specification");
	}

	@Test
	void sendNeedsNamedPlaceForEveryIncoterm() {
		for (Incoterm t : Incoterm.values()) {
			Quote q = completeQuote();
			q.setIncoterm(t);
			q.namedPlace = "  ";
			assertThat(validateForSend(q, "DE").fields()).as(t.name()).containsKey("namedPlace");
		}
	}

	@Test
	void sendNeedsCurrencyAndIncoterm() {
		Quote q = completeQuote();
		q.currency = null;
		q.setIncoterm(null);
		assertThat(validateForSend(q, "DE").fields()).containsKeys("currency", "incoterm");
	}

	@Test
	void tryOnlyForTurkishCustomers() {
		Quote q = completeQuote();
		q.currency = Currency.TRY;
		assertThat(validateForSend(q, "DE").fields()).containsKey("currency");
		assertThat(validateForSend(q, "TR").isEmpty()).isTrue();
	}

	@Test
	void sendChecksThePriceLimitAgainstTheFinalCurrency() {
		Quote q = completeQuote();
		q.lines.get(0).unitPrice = new BigDecimal("150000");
		assertThat(validateForSend(q, "DE").fields()).containsKey("lines[0].unitPrice");
		q.currency = Currency.TRY;
		assertThat(validateForSend(q, "TR").isEmpty()).isTrue();
	}

	@Test
	void sendNeedsPaymentTerms() {
		Quote noAdvance = completeQuote();
		noAdvance.advancePercent = null;
		assertThat(validateForSend(noAdvance, "DE").fields()).containsKey("advancePercent");

		Quote noBalance = completeQuote();
		noBalance.balanceMethod = null;
		assertThat(validateForSend(noBalance, "DE").fields()).containsKey("balanceMethod");

		Quote fullAdvanceWithBalance = completeQuote();
		fullAdvanceWithBalance.advancePercent = 100;
		assertThat(validateForSend(fullAdvanceWithBalance, "DE").fields()).containsKey("balanceMethod");
		fullAdvanceWithBalance.balanceMethod = null;
		assertThat(validateForSend(fullAdvanceWithBalance, "DE").isEmpty()).isTrue();

		Quote zeroAdvance = completeQuote();
		zeroAdvance.advancePercent = 0;
		assertThat(validateForSend(zeroAdvance, "DE").isEmpty()).isTrue();
	}

	@Test
	void sendNeedsLeadTime() {
		Quote none = completeQuote();
		none.leadTimeWeeksMin = null;
		none.leadTimeWeeksMax = null;
		assertThat(validateForSend(none, "DE").fields()).containsKeys("leadTimeWeeksMin", "leadTimeWeeksMax");
		Quote reversed = completeQuote();
		reversed.leadTimeWeeksMin = 8;
		assertThat(validateForSend(reversed, "DE").fields()).containsKey("leadTimeWeeksMin");
	}
}
