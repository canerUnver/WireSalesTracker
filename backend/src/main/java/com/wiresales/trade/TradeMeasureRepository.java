package com.wiresales.trade;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeMeasureRepository extends JpaRepository<TradeMeasure, UUID> {

	List<TradeMeasure> findByActiveTrueOrderByNameAscIdAsc();

	List<TradeMeasure> findAllByOrderByNameAscIdAsc();
}
