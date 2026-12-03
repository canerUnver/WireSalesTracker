package com.wiresales.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.ApiException;
import com.wiresales.common.BusinessClock;
import com.wiresales.customer.CustomerDtos.CustomerResponse;
import com.wiresales.customer.CustomerDtos.UpdateCustomerRequest;
import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteReassigner;
import com.wiresales.quote.QuoteRepository;
import com.wiresales.user.AppUser;
import com.wiresales.user.Role;
import com.wiresales.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.domain.Specification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Customer edit rules with the repositories mocked. */
class CustomerServiceUpdateTest {

	private static final Instant NOW = Instant.parse("2026-11-09T09:00:00Z");

	private final CustomerRepository customers = mock(CustomerRepository.class);
	private final QuoteRepository quotes = mock(QuoteRepository.class);
	private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
	private final OwnershipGuard guard = mock(OwnershipGuard.class);
	private final UserRepository users = mock(UserRepository.class);
	private final UUID editor = UUID.randomUUID();
	private final UUID id = UUID.randomUUID();

	private CustomerService service;
	private Customer acme;

	@BeforeEach
	void setUp() {
		service = new CustomerService(customers, quotes, users, mock(QuoteReassigner.class), guard, currentUser,
				new BusinessClock(Clock.fixed(NOW, BusinessClock.ZONE)));
		acme = new Customer("Acme GmbH", "acme", "DE", "Hans", "hans@acme.de", "123", UUID.randomUUID(), NOW.minusSeconds(60));
		when(guard.<Customer>visibleTo("ownerId")).thenReturn((root, query, cb) -> cb.conjunction());
		when(customers.findOne(any(Specification.class))).thenReturn(Optional.of(acme));
		when(currentUser.actorIdOrNull()).thenReturn(editor);
		when(guard.notFound()).thenReturn(ApiException.notFound());
	}

	private static UpdateCustomerRequest req(String name, String country, String contact, String email, String phone,
			Integer version) {
		return new UpdateCustomerRequest(name, country, contact, email, phone, version, null, null);
	}

	@Test
	void unknownIdIsNotFound() {
		UUID other = UUID.randomUUID();
		when(customers.findOne(any(Specification.class))).thenReturn(Optional.empty());
		assertThatThrownBy(() -> service.update(other, req("X", null, null, null, null, null)))
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
	}

	@Test
	void renameRecomputesNormalizedNameAndStampsTheEditor() {
		CustomerResponse r = service.update(id, req("  Beta Ltd. ", null, null, null, null, null));
		assertThat(r.name()).isEqualTo("Beta Ltd.");
		assertThat(acme.getNormalizedName()).isEqualTo("beta");
		assertThat(acme.getUpdatedBy()).isEqualTo(editor);
		assertThat(acme.getUpdatedAt()).isEqualTo(NOW);
		assertThat(r.contactName()).isEqualTo("Hans");
		verify(customers).saveAndFlush(acme);
	}

	@Test
	void renameToAnotherCustomersNameIsADuplicate() {
		UUID ownerId = UUID.randomUUID();
		Customer other = new Customer("Beta", "beta", "DE", null, null, null, ownerId, NOW);
		org.springframework.test.util.ReflectionTestUtils.setField(other, "id", UUID.randomUUID());
		when(guard.canSee(ownerId)).thenReturn(true);
		when(customers.findByCountryCodeAndNormalizedName("DE", "beta")).thenReturn(Optional.of(other));
		assertThatThrownBy(() -> service.update(id, req("BETA", null, null, null, null, null)))
				.isInstanceOfSatisfying(ApiException.class, e -> {
					assertThat(e.code()).isEqualTo("DUPLICATE_CUSTOMER");
					assertThat(e.details()).containsOnlyKeys("existingCustomerId");
				});
		verify(customers, never()).saveAndFlush(any());
	}

	@Test
	void renameToAnotherRepsCustomerNameRevealsOnlyTheOwnerName() {
		UUID ownerId = UUID.randomUUID();
		Customer other = new Customer("Beta", "beta", "DE", null, null, null, ownerId, NOW);
		org.springframework.test.util.ReflectionTestUtils.setField(other, "id", UUID.randomUUID());
		when(guard.canSee(ownerId)).thenReturn(false);
		when(users.findById(ownerId)).thenReturn(Optional.of(
				new AppUser("deniz@example.com", "Deniz Rep", Role.REP, "x", null, NOW)));
		when(customers.findByCountryCodeAndNormalizedName("DE", "beta")).thenReturn(Optional.of(other));
		assertThatThrownBy(() -> service.update(id, req("BETA", null, null, null, null, null)))
				.isInstanceOfSatisfying(ApiException.class, e -> {
					assertThat(e.code()).isEqualTo("DUPLICATE_CUSTOMER");
					assertThat(e.details()).containsOnlyKeys("ownerName").containsEntry("ownerName", "Deniz Rep");
				});
		verify(customers, never()).saveAndFlush(any());
	}

	@Test
	void caseOnlyRenameIsAllowedAndSkipsTheDuplicateLookup() {
		service.update(id, req("ACME", null, null, null, null, null));
		assertThat(acme.getName()).isEqualTo("ACME");
		verify(customers, never()).findByCountryCodeAndNormalizedName(any(), any());
	}

	@Test
	void blankContactClearsAndNullKeepsTheValue() {
		service.update(id, req(null, null, "  ", null, "", null));
		assertThat(acme.getContactName()).isNull();
		assertThat(acme.getContactPhone()).isNull();
		assertThat(acme.getContactEmail()).isEqualTo("hans@acme.de");
	}

	@Test
	void validatesNameCountryAndEmail() {
		for (UpdateCustomerRequest bad : List.of(req("  ", null, null, null, null, null),
				req(" . ", null, null, null, null, null), req(null, "XX", null, null, null, null),
				req(null, "D", null, null, null, null), req(null, null, null, "not-an-email", null, null))) {
			assertThatThrownBy(() -> service.update(id, bad))
					.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("VALIDATION_ERROR"));
		}
	}

	@Test
	void staleVersionIsAConflict() {
		assertThatThrownBy(() -> service.update(id, req("Beta", null, null, null, null, 5)))
				.isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("CONFLICT"));
	}

	@Test
	void movingAbroadIsBlockedByOpenTryQuotes() {
		Customer turkish = new Customer("Demir A.S.", "demir", "TR", null, null, null, UUID.randomUUID(), NOW);
		when(customers.findOne(any(Specification.class))).thenReturn(Optional.of(turkish));
		when(quotes.findQuoteNos(eq(id), eq(Currency.TRY), any())).thenReturn(List.of("Q-2026-00001"));
		assertThatThrownBy(() -> service.update(id, req(null, "de", null, null, null, null)))
				.isInstanceOfSatisfying(ApiException.class, e -> {
					assertThat(e.code()).isEqualTo("CUSTOMER_HAS_OPEN_TRY_QUOTES");
					assertThat(e.details()).containsEntry("quoteNumbers", List.of("Q-2026-00001"));
				});
		assertThat(turkish.getCountryCode()).isEqualTo("TR");
	}

	@Test
	void movingToTurkeyNeverChecksQuotes() {
		service.update(id, req(null, "TR", null, null, null, null));
		assertThat(acme.getCountryCode()).isEqualTo("TR");
		verify(quotes, never()).findQuoteNos(any(), any(), any());
	}

	@Test
	void noChangeWritesNothing() {
		service.update(id, req("Acme GmbH", "DE", null, null, null, null));
		verify(customers, never()).saveAndFlush(any());
	}
}
