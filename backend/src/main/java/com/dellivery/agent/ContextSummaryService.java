package com.dellivery.agent;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Message;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Keeps AI context windows bounded by compressing older PII-scrubbed turns into a concise
 * persisted summary on Conversation.
 *
 * Triggers:
 *   - Message count >= 10 and at least 4 new unsummarized messages exist
 *   - Conversation transitions to ESCALATED
 *   - Reply gap > 2 hours since previous customer/outbound activity
 */
@Service
public class ContextSummaryService {

    public static final int SLIDING_WINDOW_SIZE = 6;
    public static final int SUMMARIZE_MIN_MESSAGES = 10;
    public static final int SUMMARIZE_NEW_TURN_DELTA = 4;
    public static final Duration DELAY_TRIGGER = Duration.ofHours(2);
    public static final int MAX_SUMMARY_CHARS = 950;

    private final GeminiConversationService geminiConversationService;

    public ContextSummaryService(GeminiConversationService geminiConversationService) {
        this.geminiConversationService = geminiConversationService;
    }

    public boolean shouldSummarize(Conversation conversation, List<Message> allMessages, Instant now) {
        int total = allMessages.size();
        if (total <= SLIDING_WINDOW_SIZE) {
            return false;
        }
        int unsummarized = total - conversation.getSummarizedUpToCount();
        if (unsummarized <= 0) {
            return false;
        }
        if (conversation.getStatus() == ConversationStatus.ESCALATED) {
            return true;
        }
        if (total >= SUMMARIZE_MIN_MESSAGES && unsummarized >= SUMMARIZE_NEW_TURN_DELTA) {
            return true;
        }
        Instant lastActivity = conversation.getLastCustomerReplyAt() != null
                ? conversation.getLastCustomerReplyAt()
                : conversation.getLastOutboundAt();
        if (lastActivity != null && Duration.between(lastActivity, now).compareTo(DELAY_TRIGGER) > 0) {
            return true;
        }
        return false;
    }

    public void summarizeIfNeeded(Conversation conversation, List<Message> allMessages, Instant now) {
        if (!shouldSummarize(conversation, allMessages, now)) {
            return;
        }
        int cutoff = Math.max(0, allMessages.size() - SLIDING_WINDOW_SIZE);
        if (cutoff <= 0) {
            return;
        }
        int start = Math.min(conversation.getSummarizedUpToCount(), cutoff);
        StringBuilder olderTurns = new StringBuilder();
        for (int i = start; i < cutoff; i++) {
            Message m = allMessages.get(i);
            olderTurns.append(m.getSender().name()).append(": ").append(m.getContent()).append('\n');
        }
        String compressed = geminiConversationService.summarizeTurns(
                conversation.getContextSummary(),
                olderTurns.toString().trim(),
                conversation.getStatus().name(),
                conversation.getCurrentIntent(),
                conversation.getLastSentiment()
        );
        if (compressed.length() > MAX_SUMMARY_CHARS) {
            compressed = compressed.substring(0, MAX_SUMMARY_CHARS - 3) + "...";
        }
        conversation.setContextSummary(compressed);
        conversation.setSummarizedUpToCount(cutoff);
        conversation.setContextSummaryUpdatedAt(now);
    }

    public String formatSlidingWindow(List<Message> allMessages) {
        int start = Math.max(0, allMessages.size() - SLIDING_WINDOW_SIZE);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < allMessages.size(); i++) {
            Message m = allMessages.get(i);
            sb.append(m.getSender().name()).append(": ").append(m.getContent()).append('\n');
        }
        return sb.toString().trim();
    }
}
