package com.wiresales.pricing;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceExtraRepository extends JpaRepository<PriceExtra, UUID> {

	/** Input of the cached price list snapshot (inactive extras never apply). */
	List<PriceExtra> findByActiveTrue();

	List<PriceExtra> findAllByOrderByValidFromDescTypeAscIdAsc();
}
