package com.dellivery.timeline;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ShipmentEventRepository extends JpaRepository<ShipmentEvent, Long> {
    List<ShipmentEvent> findByShipmentIdOrderByCreatedAtAsc(Long shipmentId);
    List<ShipmentEvent> findByAwbOrderByCreatedAtAsc(String awb);
    List<ShipmentEvent> findByConversationIdOrderByCreatedAtAsc(Long conversationId);
}
