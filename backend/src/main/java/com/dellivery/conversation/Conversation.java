package com.dellivery.conversation;

import com.dellivery.shipment.Shipment;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@Entity
@Table(name = "conversations")
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String conversationCode;

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "shipment_id", nullable = false, unique = true)
    private Shipment shipment;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ConversationStatus status = ConversationStatus.CREATED;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Language language = Language.EN;

    private String currentIntent;

    private String lastSentiment;

    private Double lastEscalationScore;

    private Double lastIntentConfidence;

    private String lastDecisionSource;

    private String lastProcessingMethod;

    private String lastEmotionSignals;

    private String lastUrgency;

    @Column(length = 500)
    private String lastRoutingReason;

    private String lastAction;

    // Pending action awaiting confirmation (1-turn vs 2-turn)
    private String pendingActionType;
    private LocalDate pendingDate;
    private String pendingSlot;

    // Human takeover control
    private boolean aiPaused = false;
    private String assignedAgentEmail;

    // Reminder tracking
    private int remindersSent = 0;
    private Instant lastOutboundAt;
    private Instant lastCustomerReplyAt;

    // Structured context summary (keeps AI prompts concise)
    @Column(length = 1000)
    private String contextSummary;

    @Column(name = "summarized_up_to_count", nullable = false)
    private int summarizedUpToCount = 0;

    @Column(name = "context_summary_updated_at")
    private Instant contextSummaryUpdatedAt;

    @Column(name = "summary_preferred_date", length = 32)
    private String summaryPreferredDate;

    @Column(name = "summary_preferred_slot", length = 32)
    private String summaryPreferredSlot;

    @Column(name = "summary_open_issue", length = 255)
    private String summaryOpenIssue;

    @Column(name = "summary_customer_tone", length = 64)
    private String summaryCustomerTone;

    @Column(name = "summary_resolved_facts", length = 1000)
    private String summaryResolvedFacts;

    @Column(name = "summary_json", length = 2000)
    private String summaryJson;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public Conversation() {}

    public Conversation(String conversationCode, Shipment shipment, Language language) {
        this.conversationCode = conversationCode;
        this.shipment = shipment;
        this.language = language;
        this.status = ConversationStatus.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    @PreUpdate
    public void touch() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getConversationCode() { return conversationCode; }
    public Shipment getShipment() { return shipment; }
    public ConversationStatus getStatus() { return status; }
    public void setStatus(ConversationStatus status) { this.status = status; }
    public Language getLanguage() { return language; }
    public void setLanguage(Language language) { this.language = language; }
    public String getCurrentIntent() { return currentIntent; }
    public void setCurrentIntent(String currentIntent) { this.currentIntent = currentIntent; }
    public String getLastSentiment() { return lastSentiment; }
    public void setLastSentiment(String lastSentiment) { this.lastSentiment = lastSentiment; }
    public Double getLastEscalationScore() { return lastEscalationScore; }
    public void setLastEscalationScore(Double lastEscalationScore) { this.lastEscalationScore = lastEscalationScore; }
    public Double getLastIntentConfidence() { return lastIntentConfidence; }
    public void setLastIntentConfidence(Double lastIntentConfidence) { this.lastIntentConfidence = lastIntentConfidence; }
    public String getLastDecisionSource() { return lastDecisionSource; }
    public void setLastDecisionSource(String lastDecisionSource) { this.lastDecisionSource = lastDecisionSource; }
    public String getLastProcessingMethod() { return lastProcessingMethod; }
    public void setLastProcessingMethod(String lastProcessingMethod) { this.lastProcessingMethod = lastProcessingMethod; }
    public String getLastEmotionSignals() { return lastEmotionSignals; }
    public void setLastEmotionSignals(String lastEmotionSignals) { this.lastEmotionSignals = lastEmotionSignals; }
    public String getLastUrgency() { return lastUrgency; }
    public void setLastUrgency(String lastUrgency) { this.lastUrgency = lastUrgency; }
    public String getLastRoutingReason() { return lastRoutingReason; }
    public void setLastRoutingReason(String lastRoutingReason) { this.lastRoutingReason = lastRoutingReason; }
    public String getLastAction() { return lastAction; }
    public void setLastAction(String lastAction) { this.lastAction = lastAction; }
    public String getPendingActionType() { return pendingActionType; }
    public void setPendingActionType(String pendingActionType) { this.pendingActionType = pendingActionType; }
    public LocalDate getPendingDate() { return pendingDate; }
    public void setPendingDate(LocalDate pendingDate) { this.pendingDate = pendingDate; }
    public String getPendingSlot() { return pendingSlot; }
    public void setPendingSlot(String pendingSlot) { this.pendingSlot = pendingSlot; }
    public boolean isAiPaused() { return aiPaused; }
    public void setAiPaused(boolean aiPaused) { this.aiPaused = aiPaused; }
    public String getAssignedAgentEmail() { return assignedAgentEmail; }
    public void setAssignedAgentEmail(String assignedAgentEmail) { this.assignedAgentEmail = assignedAgentEmail; }
    public int getRemindersSent() { return remindersSent; }
    public void setRemindersSent(int remindersSent) { this.remindersSent = remindersSent; }
    public Instant getLastOutboundAt() { return lastOutboundAt; }
    public void setLastOutboundAt(Instant lastOutboundAt) { this.lastOutboundAt = lastOutboundAt; }
    public Instant getLastCustomerReplyAt() { return lastCustomerReplyAt; }
    public void setLastCustomerReplyAt(Instant lastCustomerReplyAt) { this.lastCustomerReplyAt = lastCustomerReplyAt; }
    public String getContextSummary() { return contextSummary; }
    public void setContextSummary(String contextSummary) { this.contextSummary = contextSummary; }
    public int getSummarizedUpToCount() { return summarizedUpToCount; }
    public void setSummarizedUpToCount(int summarizedUpToCount) { this.summarizedUpToCount = summarizedUpToCount; }
    public Instant getContextSummaryUpdatedAt() { return contextSummaryUpdatedAt; }
    public void setContextSummaryUpdatedAt(Instant contextSummaryUpdatedAt) { this.contextSummaryUpdatedAt = contextSummaryUpdatedAt; }
    public String getSummaryPreferredDate() { return summaryPreferredDate; }
    public void setSummaryPreferredDate(String summaryPreferredDate) { this.summaryPreferredDate = summaryPreferredDate; }
    public String getSummaryPreferredSlot() { return summaryPreferredSlot; }
    public void setSummaryPreferredSlot(String summaryPreferredSlot) { this.summaryPreferredSlot = summaryPreferredSlot; }
    public String getSummaryOpenIssue() { return summaryOpenIssue; }
    public void setSummaryOpenIssue(String summaryOpenIssue) { this.summaryOpenIssue = summaryOpenIssue; }
    public String getSummaryCustomerTone() { return summaryCustomerTone; }
    public void setSummaryCustomerTone(String summaryCustomerTone) { this.summaryCustomerTone = summaryCustomerTone; }
    public String getSummaryResolvedFacts() { return summaryResolvedFacts; }
    public void setSummaryResolvedFacts(String summaryResolvedFacts) { this.summaryResolvedFacts = summaryResolvedFacts; }
    public String getSummaryJson() { return summaryJson; }
    public void setSummaryJson(String summaryJson) { this.summaryJson = summaryJson; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public Map<String, Object> toStructuredSummaryMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("preferredDate", summaryPreferredDate);
        map.put("preferredSlot", summaryPreferredSlot);
        map.put("openIssue", summaryOpenIssue);
        map.put("customerTone", summaryCustomerTone);
        map.put("resolvedFacts", summaryResolvedFacts);
        map.put("summaryText", contextSummary);
        map.put("summarizedUpToCount", summarizedUpToCount);
        map.put("updatedAt", contextSummaryUpdatedAt);
        return map;
    }
}
