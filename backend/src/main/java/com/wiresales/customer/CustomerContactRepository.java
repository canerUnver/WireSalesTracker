package com.wiresales.customer;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerContactRepository extends JpaRepository<CustomerContact, UUID> {

	List<CustomerContact> findByCustomerIdOrderByPrimaryDescNameAscIdAsc(UUID customerId);
}
