package com.wiresales.quote;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceApprovalLineRepository extends JpaRepository<PriceApprovalLine, UUID> {

	java.util.List<PriceApprovalLine> findByApprovalIdIn(java.util.Collection<UUID> approvalIds);
}
