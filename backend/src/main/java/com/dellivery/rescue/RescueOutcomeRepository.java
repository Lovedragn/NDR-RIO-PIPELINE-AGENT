package com.dellivery.rescue;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface RescueOutcomeRepository extends JpaRepository<RescueOutcome, Long> {
    Optional<RescueOutcome> findByShipmentId(Long shipmentId);
}
