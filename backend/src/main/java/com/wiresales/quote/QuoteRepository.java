package com.wiresales.quote;

import com.wiresales.quote.QuoteEnums.QuoteStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.wiresales.quote.QuoteEnums.Currency;

public interface QuoteRepository extends JpaRepository<Quote, UUID>, JpaSpecificationExecutor<Quote> {

	long countByOwnerIdAndStatusIn(UUID ownerId, Collection<QuoteStatus> statuses);

	List<Quote> findByOwnerIdAndStatusIn(UUID ownerId, Collection<QuoteStatus> statuses);

	List<Quote> findByCustomerIdAndStatusIn(UUID customerId, Collection<QuoteStatus> statuses);

	/** Ids of WON orders awaiting confirmation without an advance or L/C date, won on or before the cutoff (auto-close job). */
	@Query("select q.id from Quote q where q.status = com.wiresales.quote.QuoteEnums.QuoteStatus.WON "
			+ "and q.orderStatus = com.wiresales.quote.QuoteEnums.OrderStatus.AWAITING_CONFIRMATION "
			+ "and q.advanceReceivedAt is null and q.lcReceivedAt is null and q.wonAt <= :cutoff order by q.id")
	List<UUID> findAutoCloseCandidates(@Param("cutoff") LocalDate cutoff);

	/** Ids only, for the expiry job (each quote is then expired in its own small transaction). */
	List<Quote> findByStatusInAndValidUntilBefore(Collection<QuoteStatus> statuses, LocalDate date);

	/** Quote numbers of a customer's quotes in the given currency and statuses (customer country-change check). */
	@Query("select q.quoteNo from Quote q where q.customerId = :customerId and q.currency = :currency "
			+ "and q.status in :statuses order by q.quoteNo")
	List<String> findQuoteNos(@Param("customerId") UUID customerId, @Param("currency") Currency currency,
			@Param("statuses") Collection<QuoteStatus> statuses);

	// ---- Manager summary: GROUP BY aggregates instead of loading every quote sent in the range.

	/** Per owner and status: count, sum of totalTons, number with incomplete tons, sum of wonTotalTons, number with incomplete won tons. */
	@Query("select q.ownerId, q.status, count(q), sum(q.totalTons), sum(case when q.tonsIncomplete = true then 1 else 0 end), "
			+ "sum(q.wonTotalTons), sum(case when q.wonTonsIncomplete = true then 1 else 0 end) from Quote q "
			+ "where q.status in :statuses and q.sentAt between :from and :to group by q.ownerId, q.status")
	List<Object[]> summaryByOwnerAndStatus(@Param("statuses") Collection<QuoteStatus> statuses,
			@Param("from") LocalDate from, @Param("to") LocalDate to);

	/** Won value per owner and currency (WON quotes with a currency and a won total only). */
	@Query("select q.ownerId, q.currency, sum(q.wonTotal) from Quote q where q.status = com.wiresales.quote.QuoteEnums.QuoteStatus.WON "
			+ "and q.currency is not null and q.wonTotal is not null and q.sentAt between :from and :to "
			+ "group by q.ownerId, q.currency")
	List<Object[]> summaryWonValue(@Param("from") LocalDate from, @Param("to") LocalDate to);

	/** LOST quotes per owner, lost reason and competitor origin (either may be null). */
	@Query("select q.ownerId, q.lostReason, q.competitorOrigin, count(q) from Quote q "
			+ "where q.status = com.wiresales.quote.QuoteEnums.QuoteStatus.LOST and q.sentAt between :from and :to "
			+ "group by q.ownerId, q.lostReason, q.competitorOrigin")
	List<Object[]> summaryLost(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
