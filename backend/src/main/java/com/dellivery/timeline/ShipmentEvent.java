package com.dellivery.timeline;

import com.dellivery.shipment.Shipment;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "shipment_events")
public class ShipmentEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false)
    private Shipment shipment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShipmentEventType eventType;

    @Column(nullable = false, length = 1000)
    private String description;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public ShipmentEvent() {}

    public ShipmentEvent(Shipment shipment, ShipmentEventType eventType, String description) {
        this.shipment = shipment;
        this.eventType = eventType;
        this.description = description;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Shipment getShipment() { return shipment; }
    public ShipmentEventType getEventType() { return eventType; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
}
