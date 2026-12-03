package com.wiresales.quote;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface QuoteActivityRepository extends JpaRepository<QuoteActivity, UUID> {

	List<QuoteActivity> findByQuoteIdOrderBySeqAsc(UUID quoteId);

	/** Latest contact date already logged on the quote (D13: the next contact may not be earlier), or null. */
	@Query("select max(a.contactedOn) from QuoteActivity a where a.quoteId = :quoteId "
			+ "and a.type = com.wiresales.quote.QuoteEnums.ActivityType.FOLLOW_UP")
	LocalDate latestContactedOn(@Param("quoteId") UUID quoteId);

	/** Postponements ("Ertele", Q87) of the quote since its last logged follow-up (all of them if there is none). */
	@Query("select count(a) from QuoteActivity a where a.quoteId = :quoteId "
			+ "and a.type = com.wiresales.quote.QuoteEnums.ActivityType.RESCHEDULE "
			+ "and a.seq > coalesce((select max(f.seq) from QuoteActivity f where f.quoteId = :quoteId "
			+ "and f.type = com.wiresales.quote.QuoteEnums.ActivityType.FOLLOW_UP), 0)")
	long postponesSinceLastFollowUp(@Param("quoteId") UUID quoteId);

	/** The same count for many quotes at once: rows are [quoteId, count]; quotes without a postponement are missing. */
	@Query("select a.quoteId, count(a) from QuoteActivity a where a.quoteId in :quoteIds "
			+ "and a.type = com.wiresales.quote.QuoteEnums.ActivityType.RESCHEDULE "
			+ "and a.seq > coalesce((select max(f.seq) from QuoteActivity f where f.quoteId = a.quoteId "
			+ "and f.type = com.wiresales.quote.QuoteEnums.ActivityType.FOLLOW_UP), 0) group by a.quoteId")
	List<Object[]> postponesSinceLastFollowUp(@Param("quoteIds") Collection<UUID> quoteIds);
}
