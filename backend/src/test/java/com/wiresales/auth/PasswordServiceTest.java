package com.wiresales.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wiresales.common.ApiException;
import java.text.Normalizer;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class PasswordServiceTest {

	private final PasswordService service = new PasswordService(new BCryptPasswordEncoder(4));
	private static final String EMAIL = "ahmet.yilmaz@example.com";
	private static final String NAME = "Ahmet Yılmaz";

	private String reasonOf(String password) {
		Throwable t = org.assertj.core.api.Assertions.catchThrowable(() -> service.validate(password, EMAIL, NAME));
		assertThat(t).isInstanceOf(ApiException.class);
		ApiException e = (ApiException) t;
		assertThat(e.code()).isEqualTo("WEAK_PASSWORD");
		assertThat(e.status().value()).isEqualTo(400);
		return (String) e.details().get("reason");
	}

	@Test
	void acceptsAPassphraseWithSpaces() {
		assertThatCode(() -> service.validate("copper wire roll 2026", EMAIL, NAME)).doesNotThrowAnyException();
	}

	@Test
	void rejectsNineCharactersAndMentionsTheByteRule() {
		assertThatCode(() -> service.validate("123456789a", EMAIL, NAME)).doesNotThrowAnyException(); // 10 is enough
		assertThat(reasonOf("abcdefghi")).isEqualTo("LENGTH");
		assertThatThrownBy(() -> service.validate("abcdefghi", EMAIL, NAME))
				.hasMessageContaining("72 bayt").hasMessageContaining("10 karakter");
	}

	@Test
	void thirtyTurkishLettersAreAcceptedAndFortyAreTooLong() {
		String thirty = "ş".repeat(30); // 60 bytes
		String forty = "ş".repeat(40); // 80 bytes
		assertThatCode(() -> service.validate(thirty, EMAIL, NAME)).doesNotThrowAnyException();
		assertThat(reasonOf(forty)).isEqualTo("LENGTH");
		assertThat(reasonOf("a".repeat(73))).isEqualTo("LENGTH");
		assertThatCode(() -> service.validate("a".repeat(72), EMAIL, NAME)).doesNotThrowAnyException();
	}

	@Test
	void rejectsIdentityCaseInsensitively() {
		assertThat(reasonOf(EMAIL)).isEqualTo("CONTAINS_IDENTITY");
		assertThat(reasonOf("AHMET.YILMAZ@EXAMPLE.COM")).isEqualTo("CONTAINS_IDENTITY");
		assertThat(reasonOf("ahmet.yilmaz")).isEqualTo("CONTAINS_IDENTITY");
		assertThat(reasonOf("ahmet yılmaz")).isEqualTo("CONTAINS_IDENTITY");
	}

	@Test
	void rejectsBlocklistedPasswords() {
		assertThat(reasonOf("company123")).isEqualTo("TOO_COMMON");
		assertThat(reasonOf("Company123")).isEqualTo("TOO_COMMON");
		assertThat(reasonOf("1234567890")).isEqualTo("TOO_COMMON");
		assertThat(reasonOf("qwertyuiop")).isEqualTo("TOO_COMMON");
		assertThat(reasonOf("password123")).isEqualTo("TOO_COMMON");
	}

	@Test
	void hashMatchesAcrossUnicodeForms() {
		String nfc = "şifre çok güzel";
		String nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD);
		String hash = service.hash(nfc);

		assertThat(hash).startsWith("$2").hasSizeLessThanOrEqualTo(100);
		assertThat(service.matches(nfd, hash)).isTrue();
		assertThat(service.matches("başka", hash)).isFalse();
	}

	@Test
	void anOverlongPasswordNeverMatchesAndNeverThrows() {
		String hash = service.hash("a".repeat(72));
		assertThat(service.matches("a".repeat(100), hash)).isFalse();
	}

	@Test
	void temporaryPasswordsAre12CharactersWithoutLookAlikes() {
		for (int i = 0; i < 200; i++) {
			assertThat(service.generateTemporaryPassword()).hasSize(12).matches("[A-HJ-NP-Za-km-np-z2-9]{12}")
					.doesNotContain("0", "O", "o", "1", "l", "I");
		}
	}
}
