package com.dellivery.rescue;

import com.dellivery.conversation.Conversation;
import com.dellivery.shipment.Shipment;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "rescue_outcomes", indexes = {
        @Index(name = "idx_rescue_outcomes_outcome", columnList = "outcome")
})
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

    @Column(length = 255)
    private String awb;

    @Column(nullable = false)
    private String outcome;

    @Column(nullable = false)
    private boolean rescued;

    @Column(name = "resolution_method", length = 100)
    private String resolutionMethod;

    @Column(nullable = false)
    private long resolutionSeconds;

    @Column(name = "ai_processing_cost", precision = 10, scale = 4)
    private BigDecimal aiProcessingCost;

    @Column(nullable = false)
    private int estimatedCostInr;

    @Column(nullable = false)
    private int estimatedRtoAvoidedInr;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at")
    private Instant updatedAt = Instant.now();

    public RescueOutcome() {}

    public RescueOutcome(Shipment shipment, Conversation conversation, String outcome,
                         boolean rescued, long resolutionSeconds, int estimatedCostInr,
                         int estimatedRtoAvoidedInr) {
        this(shipment, conversation, outcome, rescued, null, resolutionSeconds, null,
                estimatedCostInr, estimatedRtoAvoidedInr);
    }

    public RescueOutcome(Shipment shipment, Conversation conversation, String outcome,
                         boolean rescued, String resolutionMethod, long resolutionSeconds,
                         BigDecimal aiProcessingCost, int estimatedCostInr,
                         int estimatedRtoAvoidedInr) {
        this.shipment = shipment;
        this.conversation = conversation;
        this.awb = shipment != null ? shipment.getAwb() : null;
        this.outcome = outcome;
        this.rescued = rescued;
        this.resolutionMethod = resolutionMethod;
        this.resolutionSeconds = resolutionSeconds;
        this.aiProcessingCost = aiProcessingCost;
        this.estimatedCostInr = estimatedCostInr;
        this.estimatedRtoAvoidedInr = estimatedRtoAvoidedInr;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Shipment getShipment() { return shipment; }
    public Conversation getConversation() { return conversation; }
    public String getAwb() { return awb; }
    public String getOutcome() { return outcome; }
    public void setOutcome(String outcome) { this.outcome = outcome; }
    public boolean isRescued() { return rescued; }
    public void setRescued(boolean rescued) { this.rescued = rescued; }
    public String getResolutionMethod() { return resolutionMethod; }
    public void setResolutionMethod(String resolutionMethod) { this.resolutionMethod = resolutionMethod; }
    public long getResolutionSeconds() { return resolutionSeconds; }
    public BigDecimal getAiProcessingCost() { return aiProcessingCost; }
    public void setAiProcessingCost(BigDecimal aiProcessingCost) { this.aiProcessingCost = aiProcessingCost; }
    public int getEstimatedCostInr() { return estimatedCostInr; }
    public int getEstimatedRtoAvoidedInr() { return estimatedRtoAvoidedInr; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
