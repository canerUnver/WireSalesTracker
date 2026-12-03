package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.CustomerRepository;
import com.wiresales.quote.QuoteDtos.CloseLostRequest;
import com.wiresales.quote.QuoteDtos.FollowUpRequest;
import com.wiresales.quote.QuoteDtos.TargetPriceInput;
import com.wiresales.quote.QuoteDtos.WonQuantityInput;
import com.wiresales.quote.QuoteEnums.ActivityType;
import com.wiresales.quote.QuoteEnums.CompetitorOrigin;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.FollowUpChannel;
import com.wiresales.quote.QuoteEnums.FollowUpOutcome;
import com.wiresales.quote.QuoteEnums.LostReason;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.quote.QuoteEnums.Unit;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;

/** Follow-up, partial win and close-as-lost rules, with the repositories mocked. */
class QuoteWorkflowServiceTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 11, 9);

	private final QuoteRepository quotes = mock(QuoteRepository.class);
	private final QuoteActivityRepository activities = mock(QuoteActivityRepository.class);
	private final QuoteActivityLinePriceRepository linePrices = mock(QuoteActivityLinePriceRepository.class);
	private final QuoteLoader loader = mock(QuoteLoader.class);
	private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
	private final QuoteMapper mapper = mock(QuoteMapper.class);
	private final QuoteSettings settings = mock(QuoteSettings.class);
	private final List<QuoteActivity> saved = new ArrayList<>();
	private final UUID actor = UUID.randomUUID();

	private QuoteWorkflowService service;
	private Quote quote;
	private QuoteLine tonLine;
	private QuoteLine rollLine;

	@BeforeEach
	void setUp() {
		BusinessClock clock = new BusinessClock(Clock.fixed(Instant.parse("2026-11-09T09:00:00Z"), BusinessClock.ZONE));
		when(currentUser.id()).thenReturn(actor);
		when(settings.maxBackdateDays()).thenReturn(7);
		when(activities.save(any(QuoteActivity.class))).thenAnswer((InvocationOnMock i) -> {
			QuoteActivity a = i.getArgument(0);
			a.id = UUID.randomUUID();
			saved.add(a);
			return a;
		});
		service = new QuoteWorkflowService(quotes, activities, linePrices, mock(CustomerRepository.class), loader, mapper,
				settings, currentUser, clock, mock(QuotePriceChecker.class),
				mock(com.wiresales.trade.TradeService.class));

		quote = new Quote("Q-2026-00001", UUID.randomUUID(), actor, Instant.EPOCH);
		quote.status = QuoteStatus.SENT;
		quote.currency = Currency.USD;
		quote.sentAt = TODAY.minusDays(2);
		quote.validUntil = TODAY.plusDays(5);
		quote.nextFollowUpDate = TODAY;
		tonLine = line(1, Unit.TON, "20", "900", null);
		rollLine = line(2, Unit.ROLL, "400", "10", "25");
		quote.recalculate(new BigDecimal("25"));
		when(loader.owned(any())).thenReturn(quote);
	}

	private QuoteLine line(int no, Unit unit, String qty, String price, String weight) {
		QuoteLine l = new QuoteLine(quote, no);
		l.id = UUID.randomUUID();
		l.productCategory = ProductCategory.GALVANIZED_WIRE;
		l.unit = unit;
		l.quantity = new BigDecimal(qty);
		l.unitPrice = new BigDecimal(price);
		l.unitWeightKg = weight == null ? null : new BigDecimal(weight);
		quote.lines.add(l);
		return l;
	}

	private FollowUpRequest followUp(FollowUpOutcome outcome, LocalDate next, List<TargetPriceInput> targets,
			List<WonQuantityInput> won, LostReason reason, CompetitorOrigin origin, BigDecimal competitorPrice) {
		return new FollowUpRequest(FollowUpChannel.PHONE, outcome, null, next, targets, won, null, reason, null, origin,
				competitorPrice, null);
	}

	private static FollowUpRequest simple(FollowUpOutcome outcome, LocalDate next) {
		return new FollowUpRequest(FollowUpChannel.EMAIL, outcome, null, next, null, null, null, null, null, null, null, null);
	}

	private ApiException rejected(FollowUpRequest r) {
		return (ApiException) catchThrowable(() -> service.followUp(UUID.randomUUID(), r));
	}

	private static Throwable catchThrowable(Runnable r) {
		try {
			r.run();
			return null;
		}
		catch (RuntimeException e) {
			return e;
		}
	}

	@Test
	void noResponseKeepsTheStatusAndNeedsANextDate() {
		ApiException e = rejected(simple(FollowUpOutcome.NO_RESPONSE, null));
		assertThat(e.code()).isEqualTo("VALIDATION_ERROR");

		service.followUp(UUID.randomUUID(), simple(FollowUpOutcome.NO_RESPONSE, TODAY.plusDays(2)));
		assertThat(quote.status).isEqualTo(QuoteStatus.SENT);
		assertThat(quote.nextFollowUpDate).isEqualTo(TODAY.plusDays(2));
		assertThat(saved).extracting(a -> a.type).containsExactly(ActivityType.FOLLOW_UP);
	}

	@Test
	void nextDateMustBeBetweenTodayAndValidUntil() {
		assertThat(rejected(simple(FollowUpOutcome.QUESTIONS, TODAY.minusDays(1))).code()).isEqualTo("VALIDATION_ERROR");
		assertThat(rejected(simple(FollowUpOutcome.QUESTIONS, TODAY.plusDays(6))).code()).isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void counterOfferMovesToNegotiatingAndStoresTargetPricesPerLine() {
		service.followUp(UUID.randomUUID(), followUp(FollowUpOutcome.COUNTER_OFFER, TODAY.plusDays(3),
				List.of(new TargetPriceInput(tonLine.id, new BigDecimal("850"))), null, null, null, null));

		assertThat(quote.status).isEqualTo(QuoteStatus.NEGOTIATING);
		assertThat(quote.nextFollowUpDate).isEqualTo(TODAY.plusDays(3));
		assertThat(saved).extracting(a -> a.type).containsExactly(ActivityType.FOLLOW_UP, ActivityType.STATUS_CHANGE);
		assertThat(saved.get(1).fromStatus).isEqualTo(QuoteStatus.SENT);
		assertThat(saved.get(1).toStatus).isEqualTo(QuoteStatus.NEGOTIATING);
		verify(linePrices).save(any(QuoteActivityLinePrice.class));
	}

	@Test
	void counterOfferOnANegotiatingQuoteWritesNoStatusChange() {
		quote.status = QuoteStatus.NEGOTIATING;
		service.followUp(UUID.randomUUID(), simple(FollowUpOutcome.COUNTER_OFFER, TODAY.plusDays(1)));
		assertThat(saved).extracting(a -> a.type).containsExactly(ActivityType.FOLLOW_UP);
	}

	@Test
	void targetPriceMustBeForALineOfThisQuoteAndPositive() {
		FollowUpRequest foreign = followUp(FollowUpOutcome.COUNTER_OFFER, TODAY.plusDays(1),
				List.of(new TargetPriceInput(UUID.randomUUID(), BigDecimal.ONE)), null, null, null, null);
		assertThat(rejected(foreign).code()).isEqualTo("VALIDATION_ERROR");
		FollowUpRequest zero = followUp(FollowUpOutcome.COUNTER_OFFER, TODAY.plusDays(1),
				List.of(new TargetPriceInput(tonLine.id, BigDecimal.ZERO)), null, null, null, null);
		assertThat(rejected(zero).code()).isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void acceptedWithoutQuantitiesIsAFullWin() {
		service.followUp(UUID.randomUUID(), simple(FollowUpOutcome.ACCEPTED, null));

		assertThat(quote.status).isEqualTo(QuoteStatus.WON);
		assertThat(quote.nextFollowUpDate).isNull();
		assertThat(quote.wonTotal).isEqualByComparingTo(quote.quoteTotal);
		assertThat(quote.wonTotal).isEqualByComparingTo("22000.00"); // 20 t x 900 + 400 rolls x 10
		assertThat(quote.wonTotalTons).isEqualByComparingTo("30.000"); // 20 + 400 x 25 kg
		assertThat(quote.wonTonsIncomplete).isFalse();
		assertThat(saved).extracting(a -> a.type).containsExactly(ActivityType.FOLLOW_UP, ActivityType.STATUS_CHANGE);
	}

	@Test
	void partialWinCountsOnlyTheWonLines() {
		service.followUp(UUID.randomUUID(), followUp(FollowUpOutcome.ACCEPTED, null, null,
				List.of(new WonQuantityInput(rollLine.id, BigDecimal.ZERO)), null, null, null));

		assertThat(quote.wonTotal).isEqualByComparingTo("18000.00"); // only the TON line
		assertThat(quote.wonTotalTons).isEqualByComparingTo("20.000");
		assertThat(rollLine.wonQuantity).isEqualByComparingTo("0");
		assertThat(rollLine.wonValue).isEqualByComparingTo("0.00");
		assertThat(tonLine.wonQuantity).isEqualByComparingTo("20");
	}

	@Test
	void allLinesAtZeroIsRejected() {
		FollowUpRequest r = followUp(FollowUpOutcome.ACCEPTED, null, null,
				List.of(new WonQuantityInput(tonLine.id, BigDecimal.ZERO), new WonQuantityInput(rollLine.id, BigDecimal.ZERO)),
				null, null, null);
		assertThat(rejected(r).code()).isEqualTo("VALIDATION_ERROR");
		assertThat(quote.status).isEqualTo(QuoteStatus.SENT);
	}

	@Test
	void wonQuantityAboveQuotedOrWithBadDecimalsIsRejected() {
		assertThat(rejected(followUp(FollowUpOutcome.ACCEPTED, null, null,
				List.of(new WonQuantityInput(tonLine.id, new BigDecimal("20.001"))), null, null, null)).code())
				.isEqualTo("VALIDATION_ERROR");
		assertThat(rejected(followUp(FollowUpOutcome.ACCEPTED, null, null,
				List.of(new WonQuantityInput(rollLine.id, new BigDecimal("10.5"))), null, null, null)).code())
				.isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void unknownTonsOnAWonLineMarksTheWinIncomplete() {
		rollLine.unitWeightKg = null;
		quote.recalculate(new BigDecimal("25"));
		service.followUp(UUID.randomUUID(), simple(FollowUpOutcome.ACCEPTED, null));
		assertThat(quote.wonTonsIncomplete).isTrue();
		assertThat(quote.wonTotalTons).isEqualByComparingTo("20.000");
	}

	@Test
	void acceptedAndRejectedMustHaveNoNextDate() {
		assertThat(rejected(simple(FollowUpOutcome.ACCEPTED, TODAY.plusDays(1))).code()).isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void rejectedNeedsAReasonAndOtherNeedsANote() {
		assertThat(rejected(simple(FollowUpOutcome.REJECTED, null)).code()).isEqualTo("VALIDATION_ERROR");
		assertThat(rejected(followUp(FollowUpOutcome.REJECTED, null, null, null, LostReason.OTHER, null, null)).code())
				.isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void rejectedWithPriceStoresTheCompetitor() {
		service.followUp(UUID.randomUUID(), followUp(FollowUpOutcome.REJECTED, null, null, null, LostReason.PRICE,
				CompetitorOrigin.CN, new BigDecimal("780")));
		assertThat(quote.status).isEqualTo(QuoteStatus.LOST);
		assertThat(quote.lostReason).isEqualTo(LostReason.PRICE);
		assertThat(quote.competitorOrigin).isEqualTo(CompetitorOrigin.CN);
		assertThat(quote.competitorPrice).isEqualByComparingTo("780");
		assertThat(quote.nextFollowUpDate).isNull();
	}

	@Test
	void competitorFieldsAreRejectedForOtherReasons() {
		ApiException e = rejected(followUp(FollowUpOutcome.REJECTED, null, null, null, LostReason.LEAD_TIME,
				CompetitorOrigin.CN, null));
		assertThat(e.code()).isEqualTo("VALIDATION_ERROR");
		assertThat(quote.status).isEqualTo(QuoteStatus.SENT);
	}

	@Test
	void outcomeSpecificFieldsWithTheWrongOutcomeAreRejected() {
		assertThat(rejected(followUp(FollowUpOutcome.NO_RESPONSE, TODAY.plusDays(1), null, null, LostReason.PRICE, null, null))
				.code()).isEqualTo("VALIDATION_ERROR");
		assertThat(rejected(followUp(FollowUpOutcome.NO_RESPONSE, TODAY.plusDays(1), null,
				List.of(new WonQuantityInput(tonLine.id, BigDecimal.ONE)), null, null, null)).code())
				.isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void followUpOnWonLostOrExpiredIsAnInvalidTransition() {
		for (QuoteStatus status : new QuoteStatus[] { QuoteStatus.WON, QuoteStatus.LOST, QuoteStatus.EXPIRED,
				QuoteStatus.DRAFT }) {
			quote.status = status;
			ApiException e = rejected(simple(FollowUpOutcome.NO_RESPONSE, TODAY.plusDays(1)));
			assertThat(e.code()).as(status.name()).isEqualTo("INVALID_STATUS_TRANSITION");
		}
	}

	@Test
	void closeAsLostDefaultsToNoResponse() {
		quote.status = QuoteStatus.EXPIRED;
		service.closeAsLost(UUID.randomUUID(), new CloseLostRequest(null, null, null, null, null));
		assertThat(quote.status).isEqualTo(QuoteStatus.LOST);
		assertThat(quote.lostReason).isEqualTo(LostReason.NO_RESPONSE);
		assertThat(saved).extracting(a -> a.type).containsExactly(ActivityType.STATUS_CHANGE);
	}

	@Test
	void closeAsLostIsOnlyForExpiredQuotes() {
		for (QuoteStatus status : new QuoteStatus[] { QuoteStatus.SENT, QuoteStatus.NEGOTIATING, QuoteStatus.WON,
				QuoteStatus.DRAFT }) {
			quote.status = status;
			assertThatThrownBy(() -> service.closeAsLost(UUID.randomUUID(), new CloseLostRequest(null, null, null, null, null)))
					.isInstanceOfSatisfying(ApiException.class,
							e -> assertThat(e.code()).isEqualTo("INVALID_STATUS_TRANSITION"));
		}
	}

	@Test
	void closeAsLostAppliesTheSameCompetitorAndNoteRules() {
		quote.status = QuoteStatus.EXPIRED;
		assertThatThrownBy(() -> service.closeAsLost(UUID.randomUUID(),
				new CloseLostRequest(LostReason.OTHER, null, null, null, null)))
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("VALIDATION_ERROR"));
		assertThatThrownBy(() -> service.closeAsLost(UUID.randomUUID(),
				new CloseLostRequest(null, null, CompetitorOrigin.IN, null, null)))
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("VALIDATION_ERROR"));
	}

	// ------------------------------------------------------------------ Ertele (BE-13, Q87)

	private ApiException postponeRejected(LocalDate date, String note) {
		return (ApiException) catchThrowable(
				() -> service.reschedule(UUID.randomUUID(), new QuoteDtos.RescheduleRequest(date, null, note)));
	}

	@Test
	void postponeMovesTheDateAndWritesARescheduleActivityOnly() {
		service.reschedule(UUID.randomUUID(), new QuoteDtos.RescheduleRequest(TODAY.plusDays(2), null, null));
		assertThat(quote.nextFollowUpDate).isEqualTo(TODAY.plusDays(2));
		assertThat(quote.status).isEqualTo(QuoteStatus.SENT);
		assertThat(saved).extracting(a -> a.type).containsExactly(ActivityType.RESCHEDULE);
		assertThat(saved.get(0).fromDate).isEqualTo(TODAY);
		assertThat(saved.get(0).toDate).isEqualTo(TODAY.plusDays(2));
	}

	@Test
	void postponeKeepsTheDateWithinTodayAndValidUntilAndMustChangeIt() {
		assertThat(postponeRejected(TODAY.minusDays(1), null).code()).isEqualTo("VALIDATION_ERROR");
		assertThat(postponeRejected(TODAY.plusDays(6), null).code()).isEqualTo("VALIDATION_ERROR");
		assertThat(postponeRejected(TODAY, null).code()).isEqualTo("VALIDATION_ERROR"); // unchanged
		assertThat(saved).isEmpty();
	}

	@Test
	void secondPostponeInARowNeedsANote() {
		when(activities.postponesSinceLastFollowUp((UUID) any())).thenReturn(1L);
		ApiException e = postponeRejected(TODAY.plusDays(1), " ");
		assertThat(e.code()).isEqualTo("VALIDATION_ERROR");
		assertThat(e.details().toString()).contains("note");
		service.reschedule(UUID.randomUUID(), new QuoteDtos.RescheduleRequest(TODAY.plusDays(1), null, "Müşteri tatilde"));
		assertThat(saved.get(0).note).isEqualTo("Müşteri tatilde");
	}

	@Test
	void postponeIsOnlyForLiveQuotesAndFreshVersions() {
		quote.status = QuoteStatus.WON;
		assertThat(postponeRejected(TODAY.plusDays(1), null).code()).isEqualTo("INVALID_STATE");
		quote.status = QuoteStatus.SENT;
		ApiException stale = (ApiException) catchThrowable(() -> service.reschedule(UUID.randomUUID(),
				new QuoteDtos.RescheduleRequest(TODAY.plusDays(1), quote.version + 1, null)));
		assertThat(stale.code()).isEqualTo("CONFLICT");
	}
}
