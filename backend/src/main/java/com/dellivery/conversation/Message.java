package com.dellivery.conversation;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "messages")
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

    private boolean piiMasked = false;

    @Column(length = 200)
    private String piiCategoriesRedacted;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public Message() {}

    public Message(Conversation conversation, MessageSender sender, String content,
                   boolean piiMasked, String piiCategoriesRedacted) {
        this.conversation = conversation;
        this.sender = sender;
        this.content = content;
        this.piiMasked = piiMasked;
        this.piiCategoriesRedacted = piiCategoriesRedacted;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Conversation getConversation() { return conversation; }
    public MessageSender getSender() { return sender; }
    public String getContent() { return content; }
    public boolean isPiiMasked() { return piiMasked; }
    public String getPiiCategoriesRedacted() { return piiCategoriesRedacted; }
    public Instant getCreatedAt() { return createdAt; }
}
