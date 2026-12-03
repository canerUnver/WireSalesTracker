package com.wiresales.common;

import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * CSV export of a list of flat records: UTF-8 with a BOM (Excel opens Turkish characters correctly), "," separator,
 * CRLF line ends, RFC 4180 quoting, a header row with the record component names. Null becomes an empty field.
 * Formula injection guard (OWASP CSV injection): a text value starting with = + - @ tab or CR is prefixed with a single
 * quote so Excel shows it as text. Numbers (money and tons are exported as strings, e.g. "-12.50") are left as they are.
 */
public final class CsvResponse {

	private static final byte[] BOM = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };

	private CsvResponse() {
	}

	public static ResponseEntity<byte[]> of(String filename, List<? extends Record> rows, Class<? extends Record> type) {
		StringBuilder sb = new StringBuilder();
		RecordComponent[] components = type.getRecordComponents();
		for (int i = 0; i < components.length; i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(escape(components[i].getName()));
		}
		sb.append("\r\n");
		for (Record row : rows) {
			for (int i = 0; i < components.length; i++) {
				if (i > 0) {
					sb.append(',');
				}
				try {
					Object v = components[i].getAccessor().invoke(row);
					sb.append(escape(v == null ? "" : neutralize(v.toString())));
				}
				catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			}
			sb.append("\r\n");
		}
		byte[] text = sb.toString().getBytes(StandardCharsets.UTF_8);
		byte[] body = new byte[BOM.length + text.length];
		System.arraycopy(BOM, 0, body, 0, BOM.length);
		System.arraycopy(text, 0, body, BOM.length, text.length);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_TYPE, new MediaType("text", "csv", StandardCharsets.UTF_8).toString())
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
				.body(body);
	}

	/** format=csv selects the CSV export of a list; json (default) or empty is the normal response. */
	public static boolean isCsv(String format) {
		if (format == null || format.isBlank() || "json".equalsIgnoreCase(format)) {
			return false;
		}
		if ("csv".equalsIgnoreCase(format)) {
			return true;
		}
		throw ApiException.validation("format", "json veya csv olmalıdır.");
	}

	private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("[+-]?\\d+(\\.\\d+)?");

	static String neutralize(String value) {
		if (value.isEmpty() || NUMBER.matcher(value).matches()) {
			return value;
		}
		char c = value.charAt(0);
		return c == '=' || c == '+' || c == '-' || c == '@' || c == '\t' || c == '\r' ? "'" + value : value;
	}

	static String escape(String value) {
		if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
			return '"' + value.replace("\"", "\"\"") + '"';
		}
		return value;
	}
}
