package com.dellivery.rescue;

import com.dellivery.conversation.Conversation;
import com.dellivery.shipment.Shipment;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "rescue_outcomes")
public class RescueOutcome {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false, unique = true)
    private Shipment shipment;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false, unique = true)
    private Conversation conversation;

    @Column(nullable = false)
    private String outcome;

    @Column(nullable = false)
    private boolean rescued;

    @Column(nullable = false)
    private long resolutionSeconds;

    @Column(nullable = false)
    private int estimatedCostInr;

    @Column(nullable = false)
    private int estimatedRtoAvoidedInr;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public RescueOutcome() {}

    public RescueOutcome(Shipment shipment, Conversation conversation, String outcome,
                         boolean rescued, long resolutionSeconds, int estimatedCostInr,
                         int estimatedRtoAvoidedInr) {
        this.shipment = shipment;
        this.conversation = conversation;
        this.outcome = outcome;
        this.rescued = rescued;
        this.resolutionSeconds = resolutionSeconds;
        this.estimatedCostInr = estimatedCostInr;
        this.estimatedRtoAvoidedInr = estimatedRtoAvoidedInr;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Shipment getShipment() { return shipment; }
    public Conversation getConversation() { return conversation; }
    public String getOutcome() { return outcome; }
    public void setOutcome(String outcome) { this.outcome = outcome; }
    public boolean isRescued() { return rescued; }
    public void setRescued(boolean rescued) { this.rescued = rescued; }
    public long getResolutionSeconds() { return resolutionSeconds; }
    public int getEstimatedCostInr() { return estimatedCostInr; }
    public int getEstimatedRtoAvoidedInr() { return estimatedRtoAvoidedInr; }
    public Instant getCreatedAt() { return createdAt; }
}
