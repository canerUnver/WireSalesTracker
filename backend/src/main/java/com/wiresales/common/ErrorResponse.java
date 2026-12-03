package com.wiresales.common;

import java.util.Map;

/** Error body used by every endpoint. The app switches on {@code code}, never on {@code message}. */
public record ErrorResponse(String code, String message, Map<String, Object> details) {

	public static ErrorResponse of(ApiException e) {
		return new ErrorResponse(e.code(), e.getMessage(), e.details());
	}
}
