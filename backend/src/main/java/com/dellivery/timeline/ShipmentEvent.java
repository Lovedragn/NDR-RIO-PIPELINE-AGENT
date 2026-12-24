package com.dellivery.timeline;

import com.dellivery.conversation.Conversation;
import com.dellivery.shipment.Shipment;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "shipment_events", indexes = {
        @Index(name = "idx_shipment_events_awb_created", columnList = "awb, created_at"),
        @Index(name = "idx_shipment_events_conv", columnList = "conversation_id")
})
public class ShipmentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false)
    private Shipment shipment;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "conversation_id")
    private Conversation conversation;

    @Column(length = 255)
    private String awb;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShipmentEventType eventType;

    @Column(nullable = false, length = 1000)
    private String description;

    @Column(name = "event_status", nullable = false, length = 50)
    private String eventStatus = "RECORDED";

    @Column(nullable = false, length = 50)
    private String source = "AI_AGENT";

    @Column(name = "external_reference", length = 255)
    private String externalReference;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public ShipmentEvent() {}

    public ShipmentEvent(Shipment shipment, ShipmentEventType eventType, String description) {
        this(shipment, null, eventType, description, "RECORDED", "AI_AGENT", null);
    }

    public ShipmentEvent(Shipment shipment, Conversation conversation, ShipmentEventType eventType,
                         String description, String eventStatus, String source, String externalReference) {
        this.shipment = shipment;
        this.conversation = conversation;
        this.awb = shipment != null ? shipment.getAwb() : null;
        this.eventType = eventType;
        this.description = description;
        this.eventStatus = eventStatus != null ? eventStatus : "RECORDED";
        this.source = source != null ? source : "AI_AGENT";
        this.externalReference = externalReference;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Shipment getShipment() { return shipment; }
    public Conversation getConversation() { return conversation; }
    public String getAwb() { return awb; }
    public ShipmentEventType getEventType() { return eventType; }
    public String getDescription() { return description; }
    public String getEventStatus() { return eventStatus; }
    public String getSource() { return source; }
    public String getExternalReference() { return externalReference; }
    public Instant getCreatedAt() { return createdAt; }
}
