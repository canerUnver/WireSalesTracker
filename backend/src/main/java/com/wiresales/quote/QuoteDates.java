package com.wiresales.quote;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Date rules for "Mark as sent". Pure functions: "today" is passed in (Europe/Istanbul via BusinessClock), so tests can
 * fix it. Public holidays are out of scope; only Saturday and Sunday are skipped.
 */
final class QuoteDates {

	static final java.time.format.DateTimeFormatter DISPLAY = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy");
	static final int MIN_VALIDITY_DAYS = 1;
	static final int MAX_VALIDITY_DAYS = 30;

	/** Turkish display format dd.MM.yyyy used in messages. */
	static String fmt(LocalDate date) {
		return DISPLAY.format(date);
	}

	private QuoteDates() {
	}

	record SendDates(LocalDate sentAt, int validityDays, LocalDate validUntil, LocalDate nextFollowUpDate) {
	}

	/** Adds business days, skipping Saturday and Sunday: Friday + 3 is Wednesday. */
	static LocalDate addBusinessDays(LocalDate from, int days) {
		LocalDate date = from;
		int remaining = days;
		while (remaining > 0) {
			date = date.plusDays(1);
			if (date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY) {
				remaining--;
			}
		}
		return date;
	}

	/**
	 * Resolves sentAt, validity and the follow-up date. Problems are added to {@code v} (the caller throws 400) and
	 * null is returned; otherwise the result is complete.
	 *
	 * @param freightValidUntil the quote's freight validity (or null); must not be before sentAt
	 * @param inquiryReceivedAt the deal's inquiry date (D2: sentAt must not be before it); null skips the check
	 * @param previousSentAt sentAt of the revision being replaced (D5), or null when this is not a revision
	 * @param maxBackdateDays the back-dating window (setting quote.maxBackdateDays)
	 */
	static SendDates resolve(LocalDate today, LocalDate sentAtInput, Integer validityDaysInput,
			LocalDate validUntilInput, LocalDate followUpInput, int defaultValidityDays, int followUpBusinessDays,
			LocalDate freightValidUntil, LocalDate inquiryReceivedAt, LocalDate previousSentAt, int maxBackdateDays,
			Violations v) {
		int before = v.count();

		LocalDate sentAt = sentAtInput == null ? today : sentAtInput;
		if (sentAt.isAfter(today)) {
			v.add("sentAt", "Gelecek bir tarih olamaz.");
		}
		else if (sentAt.isBefore(today.minusDays(maxBackdateDays))) {
			v.add("sentAt", "En fazla " + maxBackdateDays + " gün öncesi olabilir.");
		}
		else if (inquiryReceivedAt != null && sentAt.isBefore(inquiryReceivedAt)) {
			v.add("sentAt", "Gönderim tarihi, talep tarihinden (" + fmt(inquiryReceivedAt) + ") önce olamaz.");
		}
		else if (previousSentAt != null && sentAt.isBefore(previousSentAt)) {
			v.add("sentAt", "Revizyonun gönderim tarihi, önceki revizyonun gönderim tarihinden (" + fmt(previousSentAt)
					+ ") önce olamaz.");
		}
		if (v.count() > before) {
			return null; // nothing else can be derived from a bad sentAt
		}

		if (validityDaysInput != null && (validityDaysInput < MIN_VALIDITY_DAYS || validityDaysInput > MAX_VALIDITY_DAYS)) {
			v.add("validityDays", MIN_VALIDITY_DAYS + " ile " + MAX_VALIDITY_DAYS + " gün arasında olmalıdır.");
		}
		if (validUntilInput != null && (!validUntilInput.isAfter(sentAt)
				|| validUntilInput.isAfter(sentAt.plusDays(MAX_VALIDITY_DAYS)))) {
			v.add("validUntil", "Gönderim tarihinden " + MIN_VALIDITY_DAYS + " ile " + MAX_VALIDITY_DAYS
					+ " gün sonrası arasında olmalıdır.");
		}
		if (v.count() > before) {
			return null;
		}

		int validityDays;
		if (validityDaysInput != null && validUntilInput != null) {
			if (!validUntilInput.equals(sentAt.plusDays(validityDaysInput))) {
				v.add("validUntil", "Geçerlilik gün sayısıyla uyuşmuyor.");
				return null;
			}
			validityDays = validityDaysInput;
		}
		else if (validUntilInput != null) {
			validityDays = (int) ChronoUnit.DAYS.between(sentAt, validUntilInput);
		}
		else {
			validityDays = validityDaysInput != null ? validityDaysInput : defaultValidityDays;
		}
		LocalDate validUntil = sentAt.plusDays(validityDays);
		if (validUntil.isBefore(today)) {
			// Assumption: a quote that is already past its validity on the day it is recorded makes no sense.
			v.add("validUntil", "Geçerlilik süresi zaten dolmuş (bitiş tarihi bugünden önce).");
			return null;
		}

		LocalDate followUp;
		if (followUpInput != null) {
			if (followUpInput.isBefore(today) || followUpInput.isAfter(validUntil)) {
				v.add("nextFollowUpDate", "Bugün ile geçerlilik bitiş tarihi arasında olmalıdır.");
				return null;
			}
			followUp = followUpInput;
		}
		else {
			followUp = addBusinessDays(sentAt, followUpBusinessDays);
			if (followUp.isBefore(today)) {
				followUp = today;
			}
			if (followUp.isAfter(validUntil)) {
				followUp = validUntil;
			}
		}

		if (freightValidUntil != null && freightValidUntil.isBefore(sentAt)) {
			v.add("freightValidUntil", "Navlun geçerliliği gönderim tarihinden önce bitmiş. Navlunu güncelleyin.");
			return null;
		}
		return new SendDates(sentAt, validityDays, validUntil, followUp);
	}
}
