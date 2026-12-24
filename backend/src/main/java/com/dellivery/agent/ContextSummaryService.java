package com.dellivery.agent;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Message;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps AI context windows bounded by compressing older PII-scrubbed turns into a concise
 * persisted summary plus structured summary columns on Conversation.
 *
 * Never calls Gemini synchronously inside a DB transaction:
 *   1) Computes and persists a fast deterministic summary + structured fields immediately.
 *   2) Schedules an async post-commit Gemini refinement when configured.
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
    public static final int MAX_PREFERRED_DATE_CHARS = 32;
    public static final int MAX_PREFERRED_SLOT_CHARS = 32;
    public static final int MAX_OPEN_ISSUE_CHARS = 255;
    public static final int MAX_CUSTOMER_TONE_CHARS = 64;
    public static final int MAX_RESOLVED_FACTS_CHARS = 1000;
    public static final int MAX_SUMMARY_JSON_CHARS = 2000;

    private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\b(\\d{4}-\\d{2}-\\d{2})\\b");
    private static final Pattern SLOT_PATTERN = Pattern.compile("\\b(morning|afternoon|evening)\\b", Pattern.CASE_INSENSITIVE);
    private static final ObjectMapper DEFAULT_OBJECT_MAPPER = new ObjectMapper();

    private final GeminiConversationService geminiConversationService;
    private final ConversationSummaryAsyncService asyncSummaryService;
    private final ObjectMapper objectMapper;

    @Autowired
    public ContextSummaryService(GeminiConversationService geminiConversationService,
                                 ConversationSummaryAsyncService asyncSummaryService,
                                 ObjectMapper objectMapper) {
        this.geminiConversationService = geminiConversationService;
        this.asyncSummaryService = asyncSummaryService;
        this.objectMapper = objectMapper != null ? objectMapper : DEFAULT_OBJECT_MAPPER;
    }

    public ContextSummaryService(GeminiConversationService geminiConversationService) {
        this(geminiConversationService, null, DEFAULT_OBJECT_MAPPER);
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
        StringBuilder olderTurnsBuilder = new StringBuilder();
        for (int i = start; i < cutoff; i++) {
            Message m = allMessages.get(i);
            olderTurnsBuilder.append(m.getSender().name()).append(": ").append(m.getContent()).append('\n');
        }
        String olderTurns = olderTurnsBuilder.toString().trim();
        String previousSummary = conversation.getContextSummary();
        String status = conversation.getStatus() != null ? conversation.getStatus().name() : "UNKNOWN";
        String intent = conversation.getCurrentIntent();
        String sentiment = conversation.getLastSentiment();

        // 1. Fast deterministic summary + structured fields persisted immediately in current tx
        String preferredDate = resolvePreferredDate(conversation, olderTurns);
        String preferredSlot = resolvePreferredSlot(conversation, olderTurns);
        String openIssue = resolveOpenIssue(conversation);
        String customerTone = truncate(
                sentiment != null && !sentiment.isBlank() ? sentiment.trim() : "CALM",
                MAX_CUSTOMER_TONE_CHARS
        );
        String resolvedFacts = buildResolvedFacts(previousSummary, status, intent, olderTurns);
        String compressed = buildDeterministicSummary(previousSummary, olderTurns, status, intent, customerTone);
        String summaryJson = buildSummaryJson(
                preferredDate, preferredSlot, openIssue, customerTone,
                resolvedFacts, compressed, status, intent, cutoff, now
        );

        conversation.setSummaryPreferredDate(preferredDate);
        conversation.setSummaryPreferredSlot(preferredSlot);
        conversation.setSummaryOpenIssue(openIssue);
        conversation.setSummaryCustomerTone(customerTone);
        conversation.setSummaryResolvedFacts(resolvedFacts);
        conversation.setSummaryJson(summaryJson);
        conversation.setContextSummary(compressed);
        conversation.setSummarizedUpToCount(cutoff);
        conversation.setContextSummaryUpdatedAt(now);

        // 2. Schedule async post-commit Gemini refinement (never blocks or holds DB connection)
        if (asyncSummaryService != null && conversation.getId() != null && !olderTurns.isBlank()) {
            asyncSummaryService.scheduleRefinement(
                    conversation.getId(),
                    cutoff,
                    previousSummary,
                    olderTurns,
                    status,
                    intent,
                    customerTone
            );
        }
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

    private String resolvePreferredDate(Conversation conversation, String olderTurns) {
        if (conversation.getPendingDate() != null) {
            return truncate(conversation.getPendingDate().toString(), MAX_PREFERRED_DATE_CHARS);
        }
        if (conversation.getShipment() != null && conversation.getShipment().getScheduledDate() != null) {
            return truncate(conversation.getShipment().getScheduledDate().toString(), MAX_PREFERRED_DATE_CHARS);
        }
        if (olderTurns != null) {
            Matcher matcher = ISO_DATE_PATTERN.matcher(olderTurns);
            String lastMatch = null;
            while (matcher.find()) {
                lastMatch = matcher.group(1);
            }
            if (lastMatch != null) {
                return truncate(lastMatch, MAX_PREFERRED_DATE_CHARS);
            }
        }
        return truncate(conversation.getSummaryPreferredDate(), MAX_PREFERRED_DATE_CHARS);
    }

    private String resolvePreferredSlot(Conversation conversation, String olderTurns) {
        if (conversation.getPendingSlot() != null && !conversation.getPendingSlot().isBlank()) {
            return truncate(conversation.getPendingSlot().trim().toLowerCase(Locale.ROOT), MAX_PREFERRED_SLOT_CHARS);
        }
        if (conversation.getShipment() != null
                && conversation.getShipment().getScheduledSlot() != null
                && !conversation.getShipment().getScheduledSlot().isBlank()) {
            return truncate(conversation.getShipment().getScheduledSlot().trim().toLowerCase(Locale.ROOT), MAX_PREFERRED_SLOT_CHARS);
        }
        if (olderTurns != null) {
            Matcher matcher = SLOT_PATTERN.matcher(olderTurns);
            String lastMatch = null;
            while (matcher.find()) {
                lastMatch = matcher.group(1).toLowerCase(Locale.ROOT);
            }
            if (lastMatch != null) {
                return truncate(lastMatch, MAX_PREFERRED_SLOT_CHARS);
            }
        }
        return truncate(conversation.getSummaryPreferredSlot(), MAX_PREFERRED_SLOT_CHARS);
    }

    private String resolveOpenIssue(Conversation conversation) {
        ConversationStatus status = conversation.getStatus();
        if (status == ConversationStatus.RESOLVED || status == ConversationStatus.OPTED_OUT) {
            return null;
        }
        if (status == ConversationStatus.ESCALATED) {
            String reason = conversation.getLastRoutingReason();
            if (reason != null && !reason.isBlank()) {
                return truncate("Escalated: " + reason.trim(), MAX_OPEN_ISSUE_CHARS);
            }
            return "Escalated for human review";
        }
        if (status == ConversationStatus.COLLECTING_DETAILS) {
            return "Collecting updated delivery details";
        }
        if (status == ConversationStatus.WAITING_FOR_CONFIRMATION) {
            String pending = conversation.getPendingActionType();
            if (pending != null && !pending.isBlank()) {
                return truncate("Awaiting confirmation for " + pending.trim(), MAX_OPEN_ISSUE_CHARS);
            }
            return "Awaiting customer confirmation";
        }
        if (conversation.getCurrentIntent() != null && !conversation.getCurrentIntent().isBlank()) {
            return truncate("Intent: " + conversation.getCurrentIntent().trim(), MAX_OPEN_ISSUE_CHARS);
        }
        return "Pending customer response";
    }

    private String buildResolvedFacts(String previousSummary, String status, String intent, String olderTurns) {
        StringBuilder sb = new StringBuilder();
        sb.append("Status=").append(status);
        if (intent != null && !intent.isBlank()) {
            sb.append(", Intent=").append(intent);
        }
        if (olderTurns != null && !olderTurns.isBlank()) {
            String compact = olderTurns.replaceAll("\\s+", " ").trim();
            sb.append(" | Earlier turns: ").append(compact);
        } else if (previousSummary != null && !previousSummary.isBlank()) {
            sb.append(" | ").append(previousSummary.trim());
        }
        return truncate(sb.toString(), MAX_RESOLVED_FACTS_CHARS);
    }

    private String buildDeterministicSummary(String previousSummary, String olderTurns,
                                             String status, String intent, String sentiment) {
        StringBuilder sb = new StringBuilder();
        if (previousSummary != null && !previousSummary.isBlank()) {
            sb.append(previousSummary.trim()).append(" | ");
        }
        sb.append("Status=").append(status);
        if (intent != null && !intent.isBlank()) {
            sb.append(", Intent=").append(intent);
        }
        if (sentiment != null && !sentiment.isBlank()) {
            sb.append(", Sentiment=").append(sentiment);
        }
        if (olderTurns != null && !olderTurns.isBlank()) {
            String compact = olderTurns.replaceAll("\\s+", " ").trim();
            if (compact.length() > 360) {
                compact = compact.substring(0, 357) + "...";
            }
            sb.append(" | Earlier: ").append(compact);
        }
        return truncate(sb.toString(), MAX_SUMMARY_CHARS);
    }

    private String buildSummaryJson(String preferredDate,
                                    String preferredSlot,
                                    String openIssue,
                                    String customerTone,
                                    String resolvedFacts,
                                    String summaryText,
                                    String status,
                                    String intent,
                                    int cutoff,
                                    Instant updatedAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("preferredDate", preferredDate);
        payload.put("preferredSlot", preferredSlot);
        payload.put("openIssue", openIssue);
        payload.put("customerTone", customerTone);
        payload.put("resolvedFacts", resolvedFacts);
        payload.put("summaryText", summaryText);
        payload.put("status", status);
        payload.put("intent", intent);
        payload.put("summarizedUpToCount", cutoff);
        payload.put("updatedAt", updatedAt != null ? updatedAt.toString() : null);

        try {
            String json = objectMapper.writeValueAsString(payload);
            if (json.length() <= MAX_SUMMARY_JSON_CHARS) {
                return json;
            }
            payload.put("resolvedFacts", truncate(resolvedFacts, 350));
            payload.put("summaryText", truncate(summaryText, 350));
            json = objectMapper.writeValueAsString(payload);
            if (json.length() <= MAX_SUMMARY_JSON_CHARS) {
                return json;
            }
            payload.put("resolvedFacts", null);
            payload.put("summaryText", truncate(summaryText, 200));
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, Math.max(0, maxLen - 3)) + "...";
    }
}
