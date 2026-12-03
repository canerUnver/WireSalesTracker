package com.wiresales.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.common.ApiException;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class EmailNormalizerTest {

	@Test
	void trimsAndLowercases() {
		assertThat(EmailNormalizer.normalize(" Ahmet@Example.com ")).isEqualTo("ahmet@example.com");
		assertThat(EmailNormalizer.normalizeAndValidate(" Ahmet@Example.com ")).isEqualTo("ahmet@example.com");
	}

	@Test
	void usesRootLocaleEvenWhenTheDefaultLocaleIsTurkish() {
		Locale previous = Locale.getDefault();
		Locale.setDefault(Locale.forLanguageTag("tr-TR"));
		try {
			assertThat("I".toLowerCase()).isEqualTo("ı"); // proves the trap exists
			assertThat(EmailNormalizer.normalize("IBRAHIM@example.com")).isEqualTo("ibrahim@example.com");
			assertThat(EmailNormalizer.normalizeAndValidate("IBRAHIM@example.com"))
					.isEqualTo("ibrahim@example.com");
		}
		finally {
			Locale.setDefault(previous);
		}
	}

	@Test
	void rejectsNonAsciiAndBadShapes() {
		for (String bad : new String[] { "İbrahim@example.com", "şef@example.com", "a b@example.com", "",
				"   ", "noat", "@example.com", "ahmet@", "a@b@c", "a".repeat(200) + "@x.com" }) {
			assertThatThrownBy(() -> EmailNormalizer.normalizeAndValidate(bad)).as(bad)
					.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("VALIDATION_ERROR"));
		}
		assertThat(EmailNormalizer.normalizeAndValidate("a".repeat(194) + "@x.com")).hasSize(200);
	}
}
