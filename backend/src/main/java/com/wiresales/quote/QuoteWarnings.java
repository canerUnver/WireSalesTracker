package com.wiresales.quote;

import static com.wiresales.quote.QuoteDates.fmt;

import com.wiresales.quote.QuoteEnums.OrderStatus;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.trade.TradeDtos.Warning;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Soft date warnings (docs/features/date-rules.md, section 2: D9, D11, D12, D18, D19, D17, D32 to D35). They are derived
 * from the stored dates, so every response that carries the quote shows them (send, revise, follow-up, order PATCH,
 * detail) and they never block an action. Pure functions: "today" is passed in.
 */
final class QuoteWarnings {

	/** UCP 600 article 14(c): documents are presented within 21 days after shipment. */
	static final int LC_PRESENTATION_DAYS = 21;
	/** An L/C shipment deadline within this many days is flagged (D34). */
	static final int LC_DEADLINE_ALERT_DAYS = 10;
	/** Default validity of a proforma invoice in calendar days (D35). */
	static final int PI_VALID_DAYS = 7;

	private QuoteWarnings() {
	}

	static List<Warning> forQuote(Quote q, LocalDate today) {
		List<Warning> list = new ArrayList<>();
		if (q.status == QuoteStatus.DRAFT) {
			// D12
			if (q.freightValidUntil != null && q.freightValidUntil.isBefore(today)) {
				list.add(warning("FREIGHT_DATE_PAST",
						"Navlun geçerliliği geçmiş bir tarih; göndermeden önce güncelleyin."));
			}
		}
		else if (q.status.isOpen()) {
			// D11
			if (q.freightValidUntil != null && q.validUntil != null && q.freightValidUntil.isBefore(q.validUntil)) {
				list.add(warning("FREIGHT_EXPIRES_BEFORE_VALIDITY", "Navlun geçerliliği (" + fmt(q.freightValidUntil)
						+ ") teklif geçerliliğinden (" + fmt(q.validUntil) + ") önce bitiyor; navlun değişebilir."));
			}
			// D9
			if (q.nextFollowUpDate != null && isWeekend(q.nextFollowUpDate)) {
				list.add(warning("FOLLOW_UP_WEEKEND", "Seçilen takip tarihi hafta sonuna denk geliyor."));
			}
		}
		if (q.status == QuoteStatus.WON && q.orderStatus != null && q.orderStatus != OrderStatus.CANCELLED) {
			order(q, today, list);
		}
		return list;
	}

	private static void order(Quote q, LocalDate today, List<Warning> list) {
		// D18
		if (q.wonAt != null && (before(q.piDate, q.wonAt) || before(q.advanceReceivedAt, q.wonAt)
				|| before(q.lcReceivedAt, q.wonAt))) {
			list.add(warning("ORDER_DATE_BEFORE_WIN", "Bu tarih, teklifin kazanıldığı tarihten (" + fmt(q.wonAt)
					+ ") önce. Lütfen kontrol edin."));
		}
		// D17 (soft part)
		if (before(q.advanceReceivedAt, q.inquiryReceivedAt) || before(q.lcReceivedAt, q.inquiryReceivedAt)) {
			list.add(warning("PAYMENT_BEFORE_INQUIRY", "Bu tarih talep tarihinden (" + fmt(q.inquiryReceivedAt)
					+ ") önce; cari hesaptaki avans veya mevcut bir akreditif ise sorun yok."));
		}
		// D19
		if (q.piDate != null && (before(q.advanceReceivedAt, q.piDate) || before(q.lcReceivedAt, q.piDate))) {
			list.add(warning("PAYMENT_BEFORE_PI", "Avans/akreditif tarihi proforma tarihinden (" + fmt(q.piDate)
					+ ") önce. Lütfen kontrol edin."));
		}
		// D32 (soft part)
		if (q.lcLatestShipmentDate != null && q.lcExpiryDate != null
				&& ChronoUnit.DAYS.between(q.lcLatestShipmentDate, q.lcExpiryDate) < LC_PRESENTATION_DAYS) {
			list.add(warning("LC_EXPIRY_TOO_CLOSE", "Son yükleme ile akreditif bitişi arasında " + LC_PRESENTATION_DAYS
					+ " günden az var; evrak ibrazı yetişmeyebilir."));
		}
		// D33 (soft part)
		if (q.plannedLoadingDate != null && q.lcLatestShipmentDate != null
				&& q.plannedLoadingDate.isAfter(q.lcLatestShipmentDate)) {
			list.add(warning("LOADING_AFTER_LC_SHIPMENT", "Planlanan yükleme, akreditifteki son yükleme tarihinden ("
					+ fmt(q.lcLatestShipmentDate) + ") sonra; akreditif değişikliği (amendment) gerekir."));
		}
		// D34: there is no "loaded" state yet, so every non-cancelled order is flagged.
		if (q.lcLatestShipmentDate != null) {
			long left = ChronoUnit.DAYS.between(today, q.lcLatestShipmentDate);
			if (left < 0) {
				list.add(warning("LC_SHIPMENT_DEADLINE", "Akreditif son yükleme tarihi geçti."));
			}
			else if (left <= LC_DEADLINE_ALERT_DAYS) {
				list.add(warning("LC_SHIPMENT_DEADLINE", "Akreditif son yükleme tarihine " + left + " gün kaldı."));
			}
		}
		// D35
		if (piExpired(q, today)) {
			list.add(warning("PI_EXPIRED",
					"Proforma süresi doldu, avans/akreditif gelmedi; fiyatı yeniden kontrol edin."));
		}
	}

	/** True when a payment is still missing and today is past the PI validity (explicit, or piDate + 7 days). */
	static boolean piExpired(Quote q, LocalDate today) {
		if (q.piDate == null) {
			return false;
		}
		boolean waiting = (QuoteOrderRules.advanceRequired(q.advancePercent) && q.advanceReceivedAt == null)
				|| (QuoteOrderRules.lcRequired(q.balanceMethod) && q.lcReceivedAt == null);
		LocalDate validUntil = q.piValidUntil != null ? q.piValidUntil : q.piDate.plusDays(PI_VALID_DAYS);
		return waiting && today.isAfter(validUntil);
	}

	private static boolean before(LocalDate date, LocalDate other) {
		return date != null && other != null && date.isBefore(other);
	}

	static boolean isWeekend(LocalDate date) {
		return date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
	}

	static Warning warning(String code, String message) {
		return new Warning(code, message, null);
	}
}
