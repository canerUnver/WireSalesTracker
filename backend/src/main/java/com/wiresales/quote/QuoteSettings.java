package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.Incoterm;
import com.wiresales.setting.SettingService;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Typed access to the {@code quote.*} settings. Defaults match the spec and the V2 migration. */
@Component
public class QuoteSettings {

	private static final String PLACE_PREFIX = "quote.defaultPlace.";

	private final SettingService settings;

	public QuoteSettings(SettingService settings) {
		this.settings = settings;
	}

	public int defaultValidityDays() {
		return settings.getInt("quote.defaultValidityDays", 7);
	}

	/** Days after a win before an order still awaiting confirmation is flagged overdue (default 14). */
	public int orderConfirmationAlertDays() {
		return settings.getInt("order.confirmationAlertDays", 14);
	}

	/** Days without any advance/L-C record after which a stale order is auto-closed (default 60, 30 to 365). */
	public int autoCloseDays() {
		return settings.getInt("order.autoCloseDays", 60);
	}

	/** The job and the due dates start on this day (migration date + 7). */
	public java.time.LocalDate autoCloseStartDate() {
		try {
			return settings.getString("order.autoCloseStartDate").map(s -> java.time.LocalDate.parse(s.trim()))
					.orElse(java.time.LocalDate.of(2000, 1, 1));
		}
		catch (java.time.format.DateTimeParseException e) {
			return java.time.LocalDate.of(2000, 1, 1);
		}
	}

	public int followUpBusinessDays() {
		return settings.getInt("quote.followUpBusinessDays", 3);
	}

	/** A follow-up more than this many days late is "old overdue" (setting followUp.oldOverdueDays, default 30). */
	public int oldOverdueDays() {
		return settings.getInt("followUp.oldOverdueDays", 30);
	}

	/** How many days back a sent date or a follow-up contact date may be (setting, default 7, range 1 to 21). */
	public int maxBackdateDays() {
		return settings.getInt("quote.maxBackdateDays", 7);
	}

	public BigDecimal tonsPerContainer() {
		BigDecimal value = settings.getDecimal("quote.tonsPerContainer", BigDecimal.valueOf(25));
		return value.signum() > 0 ? value : BigDecimal.valueOf(25);
	}

	/** Default named place per Incoterm, e.g. {@code EXW -> Fabrika}. Only terms that have a default appear. */
	public Map<String, String> defaultPlaces() {
		Map<String, String> places = settings.getByPrefix(PLACE_PREFIX);
		places.keySet().removeIf(key -> {
			try {
				Incoterm.valueOf(key);
				return false;
			}
			catch (IllegalArgumentException e) {
				return true;
			}
		});
		return places;
	}
}
