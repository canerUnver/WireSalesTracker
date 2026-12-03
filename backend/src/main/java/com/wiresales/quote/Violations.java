package com.wiresales.quote;

import com.wiresales.common.ApiException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Collects field errors so one 400 VALIDATION_ERROR lists everything that is wrong ({@code details.fields}). */
final class Violations {

	private final Map<String, Object> fields = new LinkedHashMap<>();

	void add(String field, String message) {
		fields.putIfAbsent(field, message);
	}

	int count() {
		return fields.size();
	}

	boolean isEmpty() {
		return fields.isEmpty();
	}

	Map<String, Object> fields() {
		return fields;
	}

	void throwIfAny() {
		if (!fields.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Girilen bilgilerde hata var. Lütfen alanları kontrol edin.",
					Map.of("fields", new LinkedHashMap<>(fields)));
		}
	}
}
