package com.wiresales.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.wiresales.auth.CurrentUserProvider;
import com.wiresales.common.BusinessClock;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

class BadgeServiceTest {

	private final QuoteRepository quotes = mock(QuoteRepository.class);
	private final PriceApprovalRepository approvals = mock(PriceApprovalRepository.class);
	private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
	private final BadgeService service = new BadgeService(quotes, approvals, currentUser,
			new BusinessClock(Clock.fixed(Instant.parse("2026-11-09T09:00:00Z"), BusinessClock.ZONE)));

	@Test
	void aManagerGetsThePendingApprovalCountAndOwnDueFollowUps() {
		when(currentUser.id()).thenReturn(UUID.randomUUID());
		when(currentUser.isManager()).thenReturn(true);
		when(quotes.count(any(Specification.class))).thenReturn(4L);
		when(approvals.countByStatus(PriceApproval.Status.PENDING)).thenReturn(2L);

		QuoteDtos.Badges badges = service.badges();

		assertThat(badges.dueFollowUps()).isEqualTo(4);
		assertThat(badges.pendingApprovals()).isEqualTo(2);
		assertThat(badges.teamOverdueFollowUps()).isEqualTo(4);
		assertThat(badges.teamAwaitingConfirmation()).isEqualTo(4);
	}

	@Test
	void aRepGetsNullPendingApprovalsAndNeverQueriesThem() {
		when(currentUser.id()).thenReturn(UUID.randomUUID());
		when(currentUser.isManager()).thenReturn(false);
		when(quotes.count(any(Specification.class))).thenReturn(1L);

		QuoteDtos.Badges badges = service.badges();

		assertThat(badges.dueFollowUps()).isEqualTo(1);
		assertThat(badges.pendingApprovals()).isNull();
		assertThat(badges.teamOverdueFollowUps()).isNull();
		assertThat(badges.teamAwaitingConfirmation()).isNull();
		verify(approvals, never()).countByStatus(any());
	}
}
