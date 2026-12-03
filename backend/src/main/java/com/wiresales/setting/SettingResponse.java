package com.wiresales.setting;

import java.time.Instant;

public record SettingResponse(String key, String value, Instant updatedAt) {

	static SettingResponse from(Setting s) {
		return new SettingResponse(s.getKey(), s.getValue(), s.getUpdatedAt());
	}
}
