package com.wiresales.pricing;

import com.wiresales.setting.SettingService;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/** Typed access to the {@code pricing.*} settings. */
@Component
public class PricingSettings {

	private final SettingService settings;

	public PricingSettings(SettingService settings) {
		this.settings = settings;
	}

	/** Largest discount below the list price a rep may quote without approval (percent, default 3). */
	public BigDecimal repMaxDiscountPct() {
		return settings.getDecimal("pricing.repMaxDiscountPct", BigDecimal.valueOf(3));
	}

	/** R22 flags a group when (max - min) / median exceeds this percentage (default 8). */
	public BigDecimal spreadFlagPct() {
		return settings.getDecimal("pricing.spreadFlagPct", BigDecimal.valueOf(8));
	}
}
