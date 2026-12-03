package com.wiresales.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CsvResponseNeutralizeTest {

	@Test
	void prefixesTextThatExcelWouldRunAsAFormula() {
		assertThat(CsvResponse.neutralize("=HYPERLINK(\"http://x\")")).isEqualTo("'=HYPERLINK(\"http://x\")");
		assertThat(CsvResponse.neutralize("+90 212 555")).isEqualTo("'+90 212 555");
		assertThat(CsvResponse.neutralize("@SUM(A1)")).isEqualTo("'@SUM(A1)");
		assertThat(CsvResponse.neutralize("-cmd")).isEqualTo("'-cmd");
	}

	@Test
	void leavesNumbersAndPlainTextAlone() {
		assertThat(CsvResponse.neutralize("-12.50")).isEqualTo("-12.50");
		assertThat(CsvResponse.neutralize("1234.567")).isEqualTo("1234.567");
		assertThat(CsvResponse.neutralize("Ferramenta Lombarda S.r.l.")).isEqualTo("Ferramenta Lombarda S.r.l.");
		assertThat(CsvResponse.neutralize("")).isEmpty();
	}
}
