package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;

import com.wiresales.quote.QuoteDates.SendDates;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class QuoteDatesTest {

	/** Monday. */
	private static final LocalDate TODAY = LocalDate.of(2026, 11, 9);

	private SendDates resolve(LocalDate sentAt, Integer days, LocalDate until, LocalDate followUp, Violations v) {
		return QuoteDates.resolve(TODAY, sentAt, days, until, followUp, 7, 3, null, null, null, 7, v);
	}

	@Test
	void businessDaysSkipTheWeekend() {
		LocalDate friday = LocalDate.of(2026, 11, 6);
		assertThat(QuoteDates.addBusinessDays(friday, 3)).isEqualTo(LocalDate.of(2026, 11, 11)); // Wednesday
		assertThat(QuoteDates.addBusinessDays(TODAY, 3)).isEqualTo(LocalDate.of(2026, 11, 12)); // Thursday
		assertThat(QuoteDates.addBusinessDays(LocalDate.of(2026, 11, 7), 1)).isEqualTo(TODAY); // Saturday + 1 = Monday
		assertThat(QuoteDates.addBusinessDays(friday, 0)).isEqualTo(friday);
	}

	@Test
	void defaultsAreSevenDaysValidityAndThreeBusinessDaysFollowUp() {
		Violations v = new Violations();
		SendDates d = resolve(null, null, null, null, v);
		assertThat(v.isEmpty()).isTrue();
		assertThat(d.sentAt()).isEqualTo(TODAY);
		assertThat(d.validityDays()).isEqualTo(7);
		assertThat(d.validUntil()).isEqualTo(TODAY.plusDays(7));
		assertThat(d.nextFollowUpDate()).isEqualTo(LocalDate.of(2026, 11, 12));
	}

	@Test
	void sentOnFridayFollowsUpOnWednesday() {
		LocalDate friday = LocalDate.of(2026, 11, 6);
		Violations v = new Violations();
		SendDates d = resolve(friday, null, null, null, v);
		assertThat(d.nextFollowUpDate()).isEqualTo(LocalDate.of(2026, 11, 11));
	}

	@Test
	void validUntilDerivesValidityDays() {
		Violations v = new Violations();
		SendDates d = resolve(null, null, TODAY.plusDays(10), null, v);
		assertThat(d.validityDays()).isEqualTo(10);
		assertThat(d.validUntil()).isEqualTo(TODAY.plusDays(10));
	}

	@Test
	void validityOutOfRangeIsRejected() {
		for (LocalDate until : new LocalDate[] { TODAY.plusDays(31), TODAY, TODAY.minusDays(1) }) {
			Violations v = new Violations();
			assertThat(resolve(null, null, until, null, v)).isNull();
			assertThat(v.fields()).containsKey("validUntil");
		}
		for (int days : new int[] { 0, 31, -1 }) {
			Violations v = new Violations();
			assertThat(resolve(null, days, null, null, v)).isNull();
			assertThat(v.fields()).containsKey("validityDays");
		}
		Violations ok = new Violations();
		assertThat(resolve(null, null, TODAY.plusDays(30), null, ok)).isNotNull();
	}

	@Test
	void bothValidityInputsMustAgree() {
		Violations bad = new Violations();
		assertThat(resolve(null, 5, TODAY.plusDays(6), null, bad)).isNull();
		assertThat(bad.fields()).containsKey("validUntil");
		Violations good = new Violations();
		assertThat(resolve(null, 5, TODAY.plusDays(5), null, good).validityDays()).isEqualTo(5);
	}

	@Test
	void sentAtWindowIsSevenDaysBackAndNeverInTheFuture() {
		Violations future = new Violations();
		assertThat(resolve(TODAY.plusDays(1), null, null, null, future)).isNull();
		assertThat(future.fields()).containsKey("sentAt");
		Violations tooOld = new Violations();
		assertThat(resolve(TODAY.minusDays(8), null, null, null, tooOld)).isNull();
		assertThat(tooOld.fields()).containsKey("sentAt");
		Violations edge = new Violations();
		assertThat(resolve(TODAY.minusDays(7), 10, null, null, edge)).isNotNull();
	}

	@Test
	void backdatedSentAtPutsTheFollowUpOnToday() {
		Violations v = new Violations();
		SendDates d = resolve(TODAY.minusDays(6), null, null, null, v);
		assertThat(d.nextFollowUpDate()).isEqualTo(TODAY);
	}

	@Test
	void defaultFollowUpIsCappedAtValidUntil() {
		Violations v = new Violations();
		SendDates d = resolve(null, 1, null, null, v);
		assertThat(d.validUntil()).isEqualTo(TODAY.plusDays(1));
		assertThat(d.nextFollowUpDate()).isEqualTo(TODAY.plusDays(1));
	}

	@Test
	void enteredFollowUpMustBeBetweenTodayAndValidUntil() {
		for (LocalDate bad : new LocalDate[] { TODAY.minusDays(1), TODAY.plusDays(8) }) {
			Violations v = new Violations();
			assertThat(resolve(null, null, null, bad, v)).isNull();
			assertThat(v.fields()).containsKey("nextFollowUpDate");
		}
		Violations v = new Violations();
		assertThat(resolve(null, null, null, TODAY, v).nextFollowUpDate()).isEqualTo(TODAY);
		assertThat(resolve(null, null, null, TODAY.plusDays(7), v).nextFollowUpDate()).isEqualTo(TODAY.plusDays(7));
		assertThat(v.isEmpty()).isTrue();
	}

	@Test
	void validityThatAlreadyEndedIsRejected() {
		Violations v = new Violations();
		// Sent 6 days ago with 3 days validity: ended 3 days ago.
		assertThat(resolve(TODAY.minusDays(6), 3, null, null, v)).isNull();
		assertThat(v.fields()).containsKey("validUntil");
	}

	@Test
	void freightValidityMustNotBeBeforeSentAt() {
		Violations v = new Violations();
		assertThat(QuoteDates.resolve(TODAY, null, null, null, null, 7, 3, TODAY.minusDays(1), null, null, 7, v)).isNull();
		assertThat(v.fields()).containsKey("freightValidUntil");
		Violations ok = new Violations();
		assertThat(QuoteDates.resolve(TODAY, null, null, null, null, 7, 3, TODAY, null, null, 7, ok)).isNotNull();
	}

	private SendDates withContext(LocalDate sentAt, LocalDate inquiry, LocalDate previous, int window, Violations v) {
		return QuoteDates.resolve(TODAY, sentAt, 30, null, null, 7, 3, null, inquiry, previous, window, v);
	}

	@Test
	void sentAtMayNotBeBeforeTheInquiryButSameDayIsFine() {
		LocalDate inquiry = TODAY.minusDays(3);
		Violations bad = new Violations();
		assertThat(withContext(TODAY.minusDays(4), inquiry, null, 7, bad)).isNull();
		assertThat(bad.fields().get("sentAt")).isEqualTo("Gönderim tarihi, talep tarihinden (06.11.2026) önce olamaz.");
		Violations ok = new Violations();
		assertThat(withContext(inquiry, inquiry, null, 7, ok)).isNotNull();
	}

	@Test
	void revisionSentAtMayNotBeBeforeThePreviousRevision() {
		LocalDate previous = TODAY.minusDays(2);
		Violations bad = new Violations();
		assertThat(withContext(TODAY.minusDays(3), null, previous, 7, bad)).isNull();
		assertThat(bad.fields().get("sentAt").toString()).contains("önceki revizyonun").contains("07.11.2026");
		Violations ok = new Violations();
		assertThat(withContext(previous, null, previous, 7, ok)).isNotNull();
	}

	@Test
	void backdatingWindowIsConfigurable() {
		Violations tooOld = new Violations();
		assertThat(withContext(TODAY.minusDays(15), null, null, 14, tooOld)).isNull();
		assertThat(tooOld.fields().get("sentAt")).isEqualTo("En fazla 14 gün öncesi olabilir.");
		Violations ok = new Violations();
		assertThat(withContext(TODAY.minusDays(14), null, null, 14, ok)).isNotNull();
		Violations narrow = new Violations();
		assertThat(withContext(TODAY.minusDays(3), null, null, 2, narrow)).isNull();
	}
}
