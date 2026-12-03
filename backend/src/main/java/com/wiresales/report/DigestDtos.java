package com.wiresales.report;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.QuoteStatus;
import com.wiresales.report.ReorderRadarDtos.RadarItem;
import com.wiresales.report.SalesReportDtos.AwaitingItem;
import com.wiresales.report.SalesReportDtos.Figures;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** R38 Weekly digest. Sections that do not apply to the caller's role are null. */
public final class DigestDtos {

	private DigestDtos() {
	}

	public enum Audience {
		MANAGER, REP
	}

	/** Sent (by sentAt), won (by wonAt) and missed (by missedAt, re-quoted quotes left out) of one Monday-Sunday week. */
	public record WeekFigures(LocalDate weekStart, Figures sent, Figures won, Figures missed) {
	}

	public record OverdueRep(UUID repId, String repName, int count, String medianDaysOverdue) {
	}

	public record OpenDeal(UUID quoteId, String quoteNo, QuoteStatus status, String customer, String country,
			UUID repId, String rep, LocalDate validUntil, String tons, boolean tonsIncomplete, String value,
			Currency currency) {
	}

	public record PendingApproval(UUID approvalId, UUID quoteId, String quoteNo, UUID repId, String rep,
			LocalDate requestedAt, String reason) {
	}

	/**
	 * Manager: all sections. Rep: only {@code overdueFollowUps} (own), {@code expiringThisWeek}, {@code lateReorders}
	 * and {@code wonNotConfirmed}, all limited to the rep's own data. {@code expiringThisWeek} = open quotes whose
	 * validity ends within 7 days from today. Each list holds at most 10 rows (the first 10 of the usual order); the
	 * {@code ...Count} fields hold the full size of the list (null where the list is null).
	 */
	public record WeeklyDigest(LocalDate weekStart, LocalDate weekEnd, Audience audience, WeekFigures week,
			WeekFigures previousWeek, WeekFigures sameWeekLastYear, Figures openPipeline, List<OpenDeal> expiringThisWeek,
			List<OverdueRep> overdueFollowUps, List<OpenDeal> topOpenDeals, List<AwaitingItem> wonNotConfirmed,
			List<RadarItem> lateReorders, List<PendingApproval> pendingPriceApprovals, Integer expiringThisWeekCount,
			Integer overdueFollowUpsCount, Integer wonNotConfirmedCount, Integer lateReordersCount,
			Integer pendingPriceApprovalsCount) {
	}
}
