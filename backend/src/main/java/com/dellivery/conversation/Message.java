package com.dellivery.conversation;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "messages", indexes = {
        @Index(name = "idx_messages_conv_created", columnList = "conversation_id, created_at")
})
public class Message {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private Conversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MessageSender sender;

    @Column(nullable = false, length = 2000)
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "message_type", nullable = false, length = 50)
    private MessageType messageType = MessageType.TEXT;

    @Column(name = "selected_payload", length = 255)
    private String selectedPayload;

    @Column(name = "detected_intent", length = 100)
    private String detectedIntent;

    @Column(name = "detected_sentiment", length = 100)
    private String detectedSentiment;

    @Column(name = "processing_method", length = 50)
    private String processingMethod;

    private boolean piiMasked = false;

    @Column(length = 200)
    private String piiCategoriesRedacted;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public Message() {}

    public Message(Conversation conversation, MessageSender sender, String content,
                   boolean piiMasked, String piiCategoriesRedacted) {
        this(conversation, sender, content, piiMasked, piiCategoriesRedacted,
                sender == MessageSender.SYSTEM ? MessageType.SYSTEM_EVENT : MessageType.TEXT,
                null, null, null, null);
    }

    public Message(Conversation conversation, MessageSender sender, String content,
                   boolean piiMasked, String piiCategoriesRedacted,
                   MessageType messageType, String selectedPayload,
                   String detectedIntent, String detectedSentiment, String processingMethod) {
        this.conversation = conversation;
        this.sender = sender;
        this.content = content;
        this.piiMasked = piiMasked;
        this.piiCategoriesRedacted = piiCategoriesRedacted;
        this.messageType = messageType != null ? messageType : MessageType.TEXT;
        this.selectedPayload = selectedPayload;
        this.detectedIntent = detectedIntent;
        this.detectedSentiment = detectedSentiment;
        this.processingMethod = processingMethod;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Conversation getConversation() { return conversation; }
    public MessageSender getSender() { return sender; }
    public String getContent() { return content; }
    public MessageType getMessageType() { return messageType; }
    public void setMessageType(MessageType messageType) { this.messageType = messageType; }
    public String getSelectedPayload() { return selectedPayload; }
    public void setSelectedPayload(String selectedPayload) { this.selectedPayload = selectedPayload; }
    public String getDetectedIntent() { return detectedIntent; }
    public void setDetectedIntent(String detectedIntent) { this.detectedIntent = detectedIntent; }
    public String getDetectedSentiment() { return detectedSentiment; }
    public void setDetectedSentiment(String detectedSentiment) { this.detectedSentiment = detectedSentiment; }
    public String getProcessingMethod() { return processingMethod; }
    public void setProcessingMethod(String processingMethod) { this.processingMethod = processingMethod; }
    public boolean isPiiMasked() { return piiMasked; }
    public String getPiiCategoriesRedacted() { return piiCategoriesRedacted; }
    public Instant getCreatedAt() { return createdAt; }
}
