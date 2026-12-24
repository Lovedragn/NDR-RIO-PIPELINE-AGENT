package com.dellivery.agent;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Runs Gemini conversation summarization asynchronously after the originating DB transaction
 * commits, so no JDBC connection is held while waiting for the external LLM call.
 */
@Service
public class ConversationSummaryAsyncService {

    private static final Logger log = LoggerFactory.getLogger(ConversationSummaryAsyncService.class);
    private static final int MAX_SUMMARY_JSON_CHARS = 2000;

    private final GeminiConversationService geminiConversationService;
    private final ConversationRepository conversationRepository;
    private final Executor summaryTaskExecutor;
    private final TransactionTemplate requiresNewTx;
    private final ObjectMapper objectMapper;

    public ConversationSummaryAsyncService(GeminiConversationService geminiConversationService,
                                           ConversationRepository conversationRepository,
                                           @Qualifier("summaryTaskExecutor") Executor summaryTaskExecutor,
                                           PlatformTransactionManager transactionManager,
                                           ObjectMapper objectMapper) {
        this.geminiConversationService = geminiConversationService;
        this.conversationRepository = conversationRepository;
        this.summaryTaskExecutor = summaryTaskExecutor;
        this.objectMapper = objectMapper;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Schedules a post-commit async Gemini refinement using only PII-scrubbed turn text.
     * Falls back to immediate async execution when no active transaction synchronization exists.
     */
    public void scheduleRefinement(Long conversationId,
                                   int targetCutoff,
                                   String previousSummary,
                                   String scrubbedOlderTurns,
                                   String status,
                                   String intent,
                                   String sentiment) {
        if (conversationId == null || scrubbedOlderTurns == null || scrubbedOlderTurns.isBlank()) {
            return;
        }
        Runnable dispatch = () -> summaryTaskExecutor.execute(() ->
                refineAndPersist(conversationId, targetCutoff, previousSummary,
                        scrubbedOlderTurns, status, intent, sentiment));

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatch.run();
                }
            });
        } else {
            dispatch.run();
        }
    }

    void refineAndPersist(Long conversationId,
                          int targetCutoff,
                          String previousSummary,
                          String scrubbedOlderTurns,
                          String status,
                          String intent,
                          String sentiment) {
        try {
            // External HTTP call happens strictly OUTSIDE any DB transaction
            String refined = geminiConversationService.refineSummaryWithGemini(
                    previousSummary, scrubbedOlderTurns, status, intent, sentiment);
            if (refined == null || refined.isBlank()) {
                return;
            }
            String bounded = truncate(refined.trim(), ContextSummaryService.MAX_SUMMARY_CHARS);
            Instant updatedAt = Instant.now();

            requiresNewTx.executeWithoutResult(txStatus ->
                    conversationRepository.findById(conversationId).ifPresent(c -> {
                        if (c.getSummarizedUpToCount() > targetCutoff) {
                            // A newer summary already superseded this snapshot
                            return;
                        }
                        c.setContextSummary(bounded);
                        c.setContextSummaryUpdatedAt(updatedAt);
                        c.setSummaryJson(rebuildSummaryJson(c, bounded, status, intent, updatedAt));
                        conversationRepository.save(c);
                    }));
        } catch (RuntimeException ex) {
            log.warn("Async conversation summary refinement failed for conversation {}: {}",
                    conversationId, ex.getMessage());
        }
    }

    private String rebuildSummaryJson(Conversation c, String summaryText, String status,
                                      String intent, Instant updatedAt) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("preferredDate", c.getSummaryPreferredDate());
        payload.put("preferredSlot", c.getSummaryPreferredSlot());
        payload.put("openIssue", c.getSummaryOpenIssue());
        payload.put("customerTone", c.getSummaryCustomerTone());
        payload.put("resolvedFacts", c.getSummaryResolvedFacts());
        payload.put("summaryText", summaryText);
        payload.put("status", status);
        payload.put("intent", intent);
        payload.put("summarizedUpToCount", c.getSummarizedUpToCount());
        payload.put("updatedAt", updatedAt.toString());

        try {
            String json = objectMapper.writeValueAsString(payload);
            if (json.length() <= MAX_SUMMARY_JSON_CHARS) {
                return json;
            }
            payload.put("resolvedFacts", truncate(c.getSummaryResolvedFacts(), 300));
            payload.put("summaryText", truncate(summaryText, 300));
            json = objectMapper.writeValueAsString(payload);
            return json.length() <= MAX_SUMMARY_JSON_CHARS ? json : c.getSummaryJson();
        } catch (JsonProcessingException ex) {
            log.warn("Could not serialize refined summary JSON for conversation {}", c.getId(), ex);
            return c.getSummaryJson();
        }
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, Math.max(0, maxLen - 3)) + "...";
    }
}
