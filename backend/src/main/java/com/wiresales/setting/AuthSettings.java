package com.wiresales.setting;

import java.time.Duration;
import org.springframework.stereotype.Component;

/** Typed access to the {@code auth.*} settings. Defaults match the spec and the migration. */
@Component
public class AuthSettings {

	private final SettingService settings;

	public AuthSettings(SettingService settings) {
		this.settings = settings;
	}

	public Duration accessTokenLifetime() {
		return Duration.ofMinutes(settings.getInt("auth.accessTokenMinutes", 15));
	}

	public Duration refreshReuseGrace() {
		return Duration.ofSeconds(settings.getInt("auth.refreshReuseGraceSeconds", 60));
	}

	public Duration temporaryPasswordLifetime() {
		return Duration.ofHours(settings.getInt("auth.temporaryPasswordHours", 72));
	}

	public Duration refreshTokenLifetime() {
		return Duration.ofDays(settings.getInt("auth.refreshTokenDays", 30));
	}

	public int loginMaxFailuresPerEmail() {
		return settings.getInt("auth.loginMaxFailuresPerEmail", 5);
	}

	public int loginMaxFailuresPerIp() {
		return settings.getInt("auth.loginMaxFailuresPerIp", 30);
	}

	public Duration loginLock() {
		return Duration.ofMinutes(settings.getInt("auth.loginLockMinutes", 15));
	}

	public int refreshMaxPerMinutePerIp() {
		return settings.getInt("auth.refreshMaxPerMinutePerIp", 30);
	}
}
