package com.dellivery.timeline;

import com.dellivery.conversation.Conversation;
import com.dellivery.shipment.Shipment;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class TimelineService {

    private final ShipmentEventRepository repository;

    public TimelineService(ShipmentEventRepository repository) {
        this.repository = repository;
    }

    public ShipmentEvent record(Shipment shipment, ShipmentEventType type, String description) {
        return repository.save(new ShipmentEvent(shipment, null, type, description, "RECORDED", "AI_AGENT", null));
    }

    public ShipmentEvent record(Shipment shipment, Conversation conversation, ShipmentEventType type,
                                String description, String eventStatus, String source, String externalReference) {
        return repository.save(new ShipmentEvent(
                shipment, conversation, type, description, eventStatus, source, externalReference));
    }

    public List<ShipmentEvent> listForShipment(Long shipmentId) {
        return repository.findByShipmentIdOrderByCreatedAtAsc(shipmentId);
    }

    public List<ShipmentEvent> listForAwb(String awb) {
        return repository.findByAwbOrderByCreatedAtAsc(awb);
    }

    public List<ShipmentEvent> listForConversation(Long conversationId) {
        return repository.findByConversationIdOrderByCreatedAtAsc(conversationId);
    }
}
