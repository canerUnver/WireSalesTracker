package com.wiresales.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.common.ApiException;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ReportSortTest {

	private static final Set<String> KEYS = Set.of("date", "customer");

	@Test
	void defaultsToNewestFirst() {
		assertThat(ReportSort.parse(null, null, KEYS)).isEqualTo(new ReportSort("date", true));
		assertThat(ReportSort.parse(" ", "", KEYS)).isEqualTo(new ReportSort("date", true));
	}

	@Test
	void otherKeysDefaultToAscendingAndDirectionIsCaseInsensitive() {
		assertThat(ReportSort.parse("customer", null, KEYS)).isEqualTo(new ReportSort("customer", false));
		assertThat(ReportSort.parse("customer", "DESC", KEYS)).isEqualTo(new ReportSort("customer", true));
		assertThat(ReportSort.parse("date", "asc", KEYS)).isEqualTo(new ReportSort("date", false));
	}

	@Test
	void unknownKeyOrDirectionIsAValidationError() {
		assertThatThrownBy(() -> ReportSort.parse("value", null, KEYS)).isInstanceOf(ApiException.class)
				.satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo("VALIDATION_ERROR"));
		assertThatThrownBy(() -> ReportSort.parse("date", "up", KEYS)).isInstanceOf(ApiException.class);
	}
}
