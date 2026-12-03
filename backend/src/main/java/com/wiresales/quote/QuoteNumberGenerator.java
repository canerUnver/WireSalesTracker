package com.wiresales.quote;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates {@code Q-{YYYY}-{5 digits}}. One counter row per year with an atomic upsert: concurrent creators queue on
 * the row lock and always receive different numbers. Assumption: the spec says "DB sequence per year"; a counter table
 * does the same without needing a DDL statement when a new year starts. If the creating transaction rolls back, the
 * number is reused (no gaps).
 */
@Component
public class QuoteNumberGenerator {

	private final JdbcTemplate jdbc;

	public QuoteNumberGenerator(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Transactional
	public String next(int year) {
		Integer value = jdbc.queryForObject("""
				INSERT INTO quote_number_counter (quote_year, last_value) VALUES (?, 1)
				ON CONFLICT (quote_year) DO UPDATE SET last_value = quote_number_counter.last_value + 1
				RETURNING last_value
				""", Integer.class, year);
		return format(year, value == null ? 1 : value);
	}

	static String format(int year, int sequence) {
		return "Q-%d-%05d".formatted(year, sequence);
	}
}
