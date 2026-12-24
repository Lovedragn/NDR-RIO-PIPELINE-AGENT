package com.dellivery.shipment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface BrandConfigRepository extends JpaRepository<BrandConfig, Long> {
    Optional<BrandConfig> findByBrandNameIgnoreCase(String brandName);
}
