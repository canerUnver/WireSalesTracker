package com.wiresales.target;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SalesTargetRepository extends JpaRepository<SalesTarget, UUID> {

	Optional<SalesTarget> findByRepIdAndMonth(UUID repId, LocalDate month);

	List<SalesTarget> findByMonthBetween(LocalDate from, LocalDate to);
}
