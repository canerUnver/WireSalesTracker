package com.wiresales.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvResponseTest {

	record Row(String name, Integer qty, String note) {
	}

	@Test
	void writesBomHeaderAndRfc4180Quoting() {
		byte[] body = CsvResponse.of("x.csv", List.of(new Row("Çağrı, Ltd", 3, "say \"hi\"\nnext"), new Row("B", null, null)),
				Row.class).getBody();
		assertThat(body[0]).isEqualTo((byte) 0xEF);
		assertThat(body[1]).isEqualTo((byte) 0xBB);
		assertThat(body[2]).isEqualTo((byte) 0xBF);
		String text = new String(body, 3, body.length - 3, StandardCharsets.UTF_8);
		assertThat(text).isEqualTo("name,qty,note\r\n\"Çağrı, Ltd\",3,\"say \"\"hi\"\"\nnext\"\r\nB,,\r\n");
	}

	@Test
	void formatParameter() {
		assertThat(CsvResponse.isCsv(null)).isFalse();
		assertThat(CsvResponse.isCsv("json")).isFalse();
		assertThat(CsvResponse.isCsv("CSV")).isTrue();
		assertThatThrownBy(() -> CsvResponse.isCsv("xml")).isInstanceOf(ApiException.class);
	}
}
