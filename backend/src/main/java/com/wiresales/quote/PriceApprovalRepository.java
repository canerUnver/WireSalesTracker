package com.wiresales.quote;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PriceApprovalRepository extends JpaRepository<PriceApproval, UUID>, JpaSpecificationExecutor<PriceApproval> {

	boolean existsByQuoteIdAndStatus(UUID quoteId, PriceApproval.Status status);

	long countByStatus(PriceApproval.Status status);

	/** Approved lines of every revision of a quote number: an approval of R1 also covers a revision R2. */
	@Query("select l from PriceApprovalLine l, PriceApproval a, Quote q where l.approvalId = a.id and a.quoteId = q.id "
			+ "and a.status = com.wiresales.quote.PriceApproval.Status.APPROVED and q.quoteNo = :quoteNo")
	List<PriceApprovalLine> findApprovedLines(@Param("quoteNo") String quoteNo);


}
