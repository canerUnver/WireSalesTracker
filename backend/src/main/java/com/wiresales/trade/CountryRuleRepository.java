package com.wiresales.trade;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CountryRuleRepository extends JpaRepository<CountryRule, String> {

	List<CountryRule> findAllByOrderByCountryCodeAsc();
}
