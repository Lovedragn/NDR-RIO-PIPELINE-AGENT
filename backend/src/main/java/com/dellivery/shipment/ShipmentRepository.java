package com.dellivery.shipment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ShipmentRepository extends JpaRepository<Shipment, Long> {
    Optional<Shipment> findByAwb(String awb);
    boolean existsByNdrId(String ndrId);
}
