package com.wiresales.pricing;

import com.wiresales.quote.QuoteEnums.Currency;
import com.wiresales.quote.QuoteEnums.ProductCategory;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceBaseRepository extends JpaRepository<PriceBase, UUID> {

	boolean existsByProductCategoryAndCurrencyAndValidFrom(ProductCategory category, Currency currency, LocalDate validFrom);

	List<PriceBase> findAllByOrderByProductCategoryAscCurrencyAscValidFromDesc();
}
