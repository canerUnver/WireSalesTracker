package com.wiresales.quote;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuoteActivityLinePriceRepository extends JpaRepository<QuoteActivityLinePrice, UUID> {

	List<QuoteActivityLinePrice> findByActivityIdIn(Collection<UUID> activityIds);
}
