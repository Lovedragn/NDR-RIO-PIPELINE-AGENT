package com.dellivery.shipment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface ShipmentRepository extends JpaRepository<Shipment, Long> {
    Optional<Shipment> findByAwb(String awb);
    boolean existsByNdrId(String ndrId);

    long countByShipmentStatus(ShipmentStatus status);

    @Query("SELECT s.reasonCode, COUNT(s) FROM Shipment s GROUP BY s.reasonCode")
    List<Object[]> countGroupedByReason();

    @Query("""
            SELECT s.brand,
                   COUNT(s),
                   SUM(CASE WHEN s.shipmentStatus IN (
                       com.dellivery.shipment.ShipmentStatus.OUT_FOR_REATTEMPT,
                       com.dellivery.shipment.ShipmentStatus.ADDRESS_UPDATED,
                       com.dellivery.shipment.ShipmentStatus.SWITCHED_TO_PREPAID,
                       com.dellivery.shipment.ShipmentStatus.DELIVERED
                   ) THEN 1 ELSE 0 END),
                   SUM(CASE WHEN s.shipmentStatus = com.dellivery.shipment.ShipmentStatus.RTO_CONFIRMED THEN 1 ELSE 0 END)
            FROM Shipment s
            GROUP BY s.brand
            ORDER BY s.brand
            """)
    List<Object[]> brandBreakdown();
}
