package com.wiresales.customer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CustomerRepository extends JpaRepository<Customer, UUID>, JpaSpecificationExecutor<Customer>, CustomerNamePaging {

	Optional<Customer> findByCountryCodeAndNormalizedName(String countryCode, String normalizedName);

	List<Customer> findByOwnerId(UUID ownerId);
}
