package com.wiresales.common;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** Business or authorization error rendered as {@code {code, message, details}} by {@link GlobalExceptionHandler}. */
public class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;
	private final Map<String, Object> details;

	public ApiException(HttpStatus status, String code, String message, Map<String, Object> details) {
		super(message);
		this.status = status;
		this.code = code;
		this.details = details == null ? Map.of() : details;
	}

	public ApiException(HttpStatus status, String code, String message) {
		this(status, code, message, Map.of());
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return code;
	}

	public Map<String, Object> details() {
		return details;
	}

	/** Same body for "does not exist" and "exists but is not visible to this rep". */
	public static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Kayıt bulunamadı.");
	}

	public static ApiException forbidden() {
		return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Bu işlem için yetkiniz yok.");
	}

	public static ApiException unauthenticated() {
		return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Giriş yapmanız gerekiyor.");
	}

	public static ApiException validation(String field, String message) {
		return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Girilen bilgilerde hata var. Lütfen alanları kontrol edin.",
				Map.of("fields", Map.of(field, message)));
	}

	public static ApiException tooManyAttempts(long retryAfterSeconds) {
		return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_ATTEMPTS",
				"Çok fazla deneme yapıldı. Lütfen daha sonra tekrar deneyin.", Map.of("retryAfterSeconds", retryAfterSeconds));
	}

	public static ApiException conflict(String code, String message) {
		return new ApiException(HttpStatus.CONFLICT, code, message);
	}

	public static ApiException unauthorized(String code, String message) {
		return new ApiException(HttpStatus.UNAUTHORIZED, code, message);
	}
}
