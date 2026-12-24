package com.dellivery.conversation;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Lightweight cross-shipment customer profile.
 * Stores ONLY language preference, opt-out state, and high-level outcome counts —
 * NEVER raw chat transcripts from previous shipments/AWBs.
 */
@Entity
@Table(name = "customer_profiles", indexes = {
        @Index(name = "idx_customer_profiles_key", columnList = "customer_key", unique = true)
})
public class CustomerProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_key", nullable = false, unique = true, length = 120)
    private String customerKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "preferred_language", nullable = false, length = 16)
    private Language preferredLanguage = Language.EN;

    @Column(name = "opted_out", nullable = false)
    private boolean optedOut = false;

    @Column(name = "prior_escalation_count", nullable = false)
    private int priorEscalationCount = 0;

    @Column(name = "prior_rto_count", nullable = false)
    private int priorRtoCount = 0;

    @Column(name = "prior_rescue_count", nullable = false)
    private int priorRescueCount = 0;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public CustomerProfile() {}

    public CustomerProfile(String customerKey, Language preferredLanguage) {
        this.customerKey = customerKey;
        this.preferredLanguage = preferredLanguage != null ? preferredLanguage : Language.EN;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public String toPromptNote() {
        StringBuilder sb = new StringBuilder();
        sb.append("Preferred language=").append(preferredLanguage.getLabel());
        if (priorEscalationCount > 0) sb.append(", prior_escalations=").append(priorEscalationCount);
        if (priorRtoCount > 0) sb.append(", prior_rtos=").append(priorRtoCount);
        if (priorRescueCount > 0) sb.append(", prior_rescues=").append(priorRescueCount);
        if (optedOut) sb.append(", opted_out=true");
        return sb.toString();
    }

    public Long getId() { return id; }
    public String getCustomerKey() { return customerKey; }
    public Language getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(Language preferredLanguage) { this.preferredLanguage = preferredLanguage; }
    public boolean isOptedOut() { return optedOut; }
    public void setOptedOut(boolean optedOut) { this.optedOut = optedOut; }
    public int getPriorEscalationCount() { return priorEscalationCount; }
    public void incrementEscalations() { this.priorEscalationCount++; }
    public int getPriorRtoCount() { return priorRtoCount; }
    public void incrementRtos() { this.priorRtoCount++; }
    public int getPriorRescueCount() { return priorRescueCount; }
    public void incrementRescues() { this.priorRescueCount++; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
