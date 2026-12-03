package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.quote.QuoteEnums.BalanceMethod;
import com.wiresales.quote.QuoteEnums.OrderStatus;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.trade.TradeDtos.Warning;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The soft date warnings are pure functions of the stored dates. */
class QuoteWarningsTest {

	/** Monday. */
	private static final LocalDate TODAY = LocalDate.of(2026, 11, 9);

	private static Quote quote(QuoteStatus status) {
		Quote q = new Quote("Q-2026-00001", UUID.randomUUID(), UUID.randomUUID(), Instant.parse("2026-11-09T09:00:00Z"));
		q.status = status;
		q.inquiryReceivedAt = LocalDate.of(2026, 11, 2);
		return q;
	}

	private static Quote wonOrder() {
		Quote q = quote(QuoteStatus.WON);
		q.orderStatus = OrderStatus.AWAITING_CONFIRMATION;
		q.advancePercent = 30;
		q.balanceMethod = BalanceMethod.LC_AT_SIGHT;
		q.wonAt = LocalDate.of(2026, 11, 6);
		return q;
	}

	private static List<String> codes(Quote q) {
		return QuoteWarnings.forQuote(q, TODAY).stream().map(Warning::code).toList();
	}

	@Test
	void aWeekendFollowUpDateWarnsOnlyOnLiveQuotes() {
		Quote q = quote(QuoteStatus.SENT);
		q.nextFollowUpDate = LocalDate.of(2026, 11, 14); // Saturday
		assertThat(codes(q)).containsExactly("FOLLOW_UP_WEEKEND");
		q.nextFollowUpDate = LocalDate.of(2026, 11, 16); // Monday
		assertThat(codes(q)).isEmpty();
		q.status = QuoteStatus.WON;
		q.nextFollowUpDate = LocalDate.of(2026, 11, 14);
		assertThat(codes(q)).isEmpty();
	}

	@Test
	void freightValidityWarnsOnDraftsAndSentQuotesWithTheirOwnCodes() {
		Quote draft = quote(QuoteStatus.DRAFT);
		draft.freightValidUntil = TODAY.minusDays(1);
		assertThat(codes(draft)).containsExactly("FREIGHT_DATE_PAST");
		draft.freightValidUntil = TODAY; // today is still valid
		assertThat(codes(draft)).isEmpty();

		Quote sent = quote(QuoteStatus.SENT);
		sent.validUntil = LocalDate.of(2026, 11, 16);
		sent.freightValidUntil = LocalDate.of(2026, 11, 12);
		assertThat(codes(sent)).containsExactly("FREIGHT_EXPIRES_BEFORE_VALIDITY");
		sent.freightValidUntil = sent.validUntil; // same day is fine
		assertThat(codes(sent)).isEmpty();
	}

	@Test
	void orderDatesBeforeTheWinTheInquiryOrThePiAreWarned() {
		Quote q = wonOrder();
		q.piDate = LocalDate.of(2026, 11, 5);
		assertThat(codes(q)).containsExactly("ORDER_DATE_BEFORE_WIN");
		q.advanceReceivedAt = LocalDate.of(2026, 11, 3);
		assertThat(codes(q)).containsExactly("ORDER_DATE_BEFORE_WIN", "PAYMENT_BEFORE_PI");
		q.lcReceivedAt = LocalDate.of(2026, 10, 20);
		assertThat(codes(q)).containsExactly("ORDER_DATE_BEFORE_WIN", "PAYMENT_BEFORE_INQUIRY", "PAYMENT_BEFORE_PI");
		// A cancelled order is history: no warnings.
		q.orderStatus = OrderStatus.CANCELLED;
		assertThat(codes(q)).isEmpty();
	}

	@Test
	void lcDatesWarnAboutTheDocumentPeriodLoadingAndTheDeadline() {
		Quote q = wonOrder();
		q.lcLatestShipmentDate = LocalDate.of(2026, 12, 20);
		q.lcExpiryDate = LocalDate.of(2027, 1, 9); // exactly 20 days: too close
		assertThat(codes(q)).containsExactly("LC_EXPIRY_TOO_CLOSE");
		q.lcExpiryDate = LocalDate.of(2027, 1, 10); // exactly 21 days: fine
		assertThat(codes(q)).isEmpty();
		q.plannedLoadingDate = LocalDate.of(2026, 12, 21);
		assertThat(codes(q)).containsExactly("LOADING_AFTER_LC_SHIPMENT");
		q.plannedLoadingDate = q.lcLatestShipmentDate;
		assertThat(codes(q)).isEmpty();

		q.lcLatestShipmentDate = TODAY.plusDays(10);
		assertThat(QuoteWarnings.forQuote(q, TODAY)).extracting(Warning::message)
				.contains("Akreditif son yükleme tarihine 10 gün kaldı.");
		q.lcLatestShipmentDate = TODAY.plusDays(11);
		assertThat(codes(q)).doesNotContain("LC_SHIPMENT_DEADLINE");
		q.lcLatestShipmentDate = TODAY;
		assertThat(QuoteWarnings.forQuote(q, TODAY)).extracting(Warning::message)
				.contains("Akreditif son yükleme tarihine 0 gün kaldı.");
		q.lcLatestShipmentDate = TODAY.minusDays(1);
		assertThat(QuoteWarnings.forQuote(q, TODAY)).extracting(Warning::message)
				.contains("Akreditif son yükleme tarihi geçti.");
	}

	@Test
	void theProformaExpiresSevenDaysAfterItsDateUnlessExtendedOrPaid() {
		Quote q = wonOrder();
		q.piDate = LocalDate.of(2026, 11, 2); // valid until 11-09 = today
		assertThat(QuoteWarnings.piExpired(q, TODAY)).isFalse();
		assertThat(QuoteWarnings.piExpired(q, TODAY.plusDays(1))).isTrue();
		q.piValidUntil = LocalDate.of(2026, 11, 20);
		assertThat(QuoteWarnings.piExpired(q, TODAY.plusDays(1))).isFalse();
		q.piValidUntil = null;
		q.advanceReceivedAt = LocalDate.of(2026, 11, 8);
		assertThat(QuoteWarnings.piExpired(q, TODAY.plusDays(1))).as("L/C still missing").isTrue();
		q.lcReceivedAt = LocalDate.of(2026, 11, 8);
		assertThat(QuoteWarnings.piExpired(q, TODAY.plusDays(1))).as("everything received").isFalse();
		Quote noPi = wonOrder();
		assertThat(QuoteWarnings.piExpired(noPi, TODAY.plusDays(30))).isFalse();
	}
}
