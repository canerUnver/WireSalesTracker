package com.wiresales.report;

import com.wiresales.common.ApiException;
import java.util.Locale;
import java.util.Set;

/** Validated {@code sort} / {@code dir} of a report list. Default: key {@code date}, newest first; without dir other keys sort ascending. */
public record ReportSort(String key, boolean desc) {

	static final String DEFAULT_KEY = "date";

	/** @throws ApiException 400 VALIDATION_ERROR for an unknown key or direction */
	static ReportSort parse(String sort, String dir, Set<String> allowedKeys) {
		String key = sort == null || sort.isBlank() ? DEFAULT_KEY : sort.trim();
		if (!allowedKeys.contains(key)) {
			throw ApiException.validation("sort", "Geçersiz sıralama alanı. İzin verilenler: " + allowedKeys.stream().sorted().toList());
		}
		if (dir == null || dir.isBlank()) {
			return new ReportSort(key, DEFAULT_KEY.equals(key)); // date: newest first; every other key: ascending
		}
		return switch (dir.trim().toLowerCase(Locale.ROOT)) {
			case "asc" -> new ReportSort(key, false);
			case "desc" -> new ReportSort(key, true);
			default -> throw ApiException.validation("dir", "Geçersiz sıralama yönü; asc veya desc olmalıdır.");
		};
	}

	static ReportSort defaultSort() {
		return new ReportSort(DEFAULT_KEY, true);
	}
}
