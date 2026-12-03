package com.wiresales.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.auth.OwnershipGuard;
import com.wiresales.common.BusinessClock;
import com.wiresales.quote.QuoteReassigner;
import com.wiresales.quote.QuoteRepository;
import com.wiresales.user.AppUser;
import com.wiresales.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Customer browse: paging parameters, owner scope, page assembly in the order PostgreSQL returned (repositories
 * mocked; the Turkish collation itself is covered by CustomerOrderIntegrationTest).
 */
class CustomerServiceSearchTest {

	private static final Instant NOW = Instant.parse("2026-11-09T09:00:00Z");

	private final CustomerRepository customers = mock(CustomerRepository.class);
	private final UserRepository users = mock(UserRepository.class);
	private final OwnershipGuard guard = mock(OwnershipGuard.class);
	private CustomerService service;
	private final UUID owner = UUID.randomUUID();
	private List<Customer> all;

	@BeforeEach
	void setUp() {
		service = new CustomerService(customers, mock(QuoteRepository.class), users, mock(QuoteReassigner.class), guard,
				mock(CurrentUserProvider.class), new BusinessClock(Clock.fixed(NOW, BusinessClock.ZONE)));
		when(guard.visibleOwnerId()).thenReturn(Optional.empty());
		AppUser rep = mock(AppUser.class);
		when(rep.getId()).thenReturn(owner);
		when(rep.getFullName()).thenReturn("Can Rep");
		when(users.findAllById(any())).thenReturn(List.of(rep));
		all = List.of("Cem", "Çelik", "Zeta").stream()
				.map(n -> new Customer(n, n.toLowerCase(), "TR", null, null, null, owner, NOW)).toList();
		// Entities get their id from Hibernate; give the test objects ids through reflection-free mocks of the repository.
		List<UUID> ids = all.stream().map(c -> UUID.randomUUID()).toList();
		for (int i = 0; i < all.size(); i++) {
			setId(all.get(i), ids.get(i));
		}
		// The database returns the page ids in sort order; findAllById returns them in any order.
		when(customers.count(any(), any())).thenReturn(3L);
		when(customers.pageIds(any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), any(),
				org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyLong())).thenReturn(ids);
		when(customers.stats(any(), any())).thenReturn(java.util.Map.of());
		when(customers.findAllById(any())).thenReturn(List.of(all.get(2), all.get(0), all.get(1)));
	}

	private static void setId(Customer c, UUID id) {
		try {
			var f = Customer.class.getDeclaredField("id");
			f.setAccessible(true);
			f.set(c, id);
		}
		catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static final java.time.LocalDate TODAY = java.time.LocalDate.of(2026, 11, 9);

	private static CustomerNamePaging.Filter filter(UUID owner, String key) {
		return new CustomerNamePaging.Filter(owner, key, null, null, null, null);
	}

	@Test
	void keepsTheDatabaseOrderAndReportsTheTotalAndOwnerName() {
		CustomerService.CustomerList list = service.search("", null, null);
		assertThat(list.items().stream().map(CustomerDtos.CustomerResponse::name).toList())
				.containsExactly("Cem", "Çelik", "Zeta");
		assertThat(list.total()).isEqualTo(3);
		assertThat(list.items().get(0).ownerName()).isEqualTo("Can Rep");
		assertThat(list.items().get(0).openQuoteCount()).isZero();
		assertThat(list.items().get(0).wonTons12m()).isEqualTo("0.000");
		verify(customers).pageIds(eq(filter(null, null)), eq(CustomerNamePaging.SortKey.NAME), eq(false), eq(TODAY), eq(50),
				eq(0L));
	}

	@Test
	void passesPageOffsetSearchKeyAndCapsTheSize() {
		service.search("  ÇELIK ", 2, 1000);
		verify(customers).pageIds(eq(filter(null, "celik")), eq(CustomerNamePaging.SortKey.NAME), eq(false), eq(TODAY),
				eq(200), eq(400L));
		service.search(null, -4, 0);
		verify(customers).pageIds(eq(filter(null, null)), eq(CustomerNamePaging.SortKey.NAME), eq(false), eq(TODAY), eq(1),
				eq(0L));
	}

	@Test
	void aSearchIsPagedLikeABrowseListWithTheSameDefaultSize() {
		service.search("ab", null, null);
		verify(customers).pageIds(eq(filter(null, "ab")), eq(CustomerNamePaging.SortKey.NAME), eq(false), eq(TODAY), eq(50),
				eq(0L));
	}

	@Test
	void aRepOnlySeesOwnCustomersAndTheirOwnerIdFilterIsIgnored() {
		when(guard.visibleOwnerId()).thenReturn(Optional.of(owner));
		service.search("ab", null, null, new CustomerService.ListParams(null, null, UUID.randomUUID(), null, null, null, null));
		verify(customers).pageIds(eq(filter(owner, "ab")), eq(CustomerNamePaging.SortKey.NAME), eq(false), eq(TODAY), eq(50),
				eq(0L));
		verify(customers).count(eq(filter(owner, "ab")), eq(TODAY));
	}

	@Test
	void aManagerMayNarrowToOneRepAndPickASortKeyAndDirection() {
		UUID rep = UUID.randomUUID();
		service.search("", null, null, new CustomerService.ListParams("de", Customer.Segment.DISTRIBUTOR, rep, true,
				CustomerNamePaging.LastQuote.OVER_180, "wonTons12m", "desc"));
		verify(customers).pageIds(
				eq(new CustomerNamePaging.Filter(rep, null, "DE", "DISTRIBUTOR", true, CustomerNamePaging.LastQuote.OVER_180)),
				eq(CustomerNamePaging.SortKey.WON_TONS_12M), eq(true), eq(TODAY), eq(50), eq(0L));
	}

	@Test
	void anUnknownSortKeyOrDirectionIsAValidationError() {
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.search("", null, null,
				new CustomerService.ListParams(null, null, null, null, null, "revenue", null)))
				.isInstanceOf(com.wiresales.common.ApiException.class).hasFieldOrPropertyWithValue("code", "VALIDATION_ERROR")
				.satisfies(e -> assertThat(((com.wiresales.common.ApiException) e).details().toString()).contains("sort="));
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.search("", null, null,
				new CustomerService.ListParams(null, null, null, null, null, "name", "up")))
				.isInstanceOf(com.wiresales.common.ApiException.class)
				.satisfies(e -> assertThat(((com.wiresales.common.ApiException) e).details().toString()).contains("dir="));
	}

	@Test
	void aTextWithoutSearchableCharactersFindsNothing() {
		assertThat(service.search("..", null, null).items()).isEmpty();
	}
}
