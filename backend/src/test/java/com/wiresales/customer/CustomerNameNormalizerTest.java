package com.wiresales.customer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class CustomerNameNormalizerTest {

	@Test
	void acmeGmbhAndAcmeShareOneKey() {
		assertThat(CustomerNameNormalizer.normalize("Acme GmbH")).isEqualTo("acme");
		assertThat(CustomerNameNormalizer.normalize("ACME")).isEqualTo("acme");
	}

	@Test
	void turkishLegalSuffixAndCharactersMatchTheAsciiSpelling() {
		assertThat(CustomerNameNormalizer.normalize("Demir A.Ş.")).isEqualTo("demir");
		assertThat(CustomerNameNormalizer.normalize("demir as")).isEqualTo("demir");
		assertThat(CustomerNameNormalizer.normalize("Çelik Tel Sanayi Ltd. Şti.")).isEqualTo("celik tel sanayi ltd sti");
		assertThat(CustomerNameNormalizer.normalize("İSTANBUL IĞDIR")).isEqualTo("istanbul igdir");
	}

	@Test
	void turkishDefaultLocaleDoesNotChangeTheResult() {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("tr-TR"));
			assertThat(CustomerNameNormalizer.normalize("KARIN INC")).isEqualTo("karin");
		}
		finally {
			Locale.setDefault(previous);
		}
	}

	@Test
	void suffixesAreRemovedRepeatedlyFromTheEndOnly() {
		assertThat(CustomerNameNormalizer.normalize("Acme Co Ltd")).isEqualTo("acme co");
		assertThat(CustomerNameNormalizer.normalize("Acme Co Ltd Inc")).isEqualTo("acme co");
		assertThat(CustomerNameNormalizer.normalize("Inc Acme")).isEqualTo("inc acme");
		assertThat(CustomerNameNormalizer.normalize("Acme S.R.L.")).isEqualTo("acme");
		assertThat(CustomerNameNormalizer.normalize("Acme B.V.")).isEqualTo("acme");
		assertThat(CustomerNameNormalizer.normalize("Acme, LLC")).isEqualTo("acme");
	}

	@Test
	void aNameThatIsOnlyASuffixIsKeptButAnEmptyNameStaysEmpty() {
		assertThat(CustomerNameNormalizer.normalize("As")).isEqualTo("as");
		assertThat(CustomerNameNormalizer.normalize("  . , ")).isEmpty();
	}

	@Test
	void singleLettersAreJoined() {
		assertThat(CustomerNameNormalizer.normalize("A.B.C. Trading")).isEqualTo("abc trading");
	}

	@Test
	void searchKeyFallsBackWhenEverythingIsStripped() {
		assertThat(CustomerNameNormalizer.searchKey("Acme GmbH")).isEqualTo("acme");
		assertThat(CustomerNameNormalizer.searchKey("ltd")).isEqualTo("ltd");
	}
}
