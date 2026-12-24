package com.dellivery.agent;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationRepository;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Language;
import com.dellivery.conversation.Message;
import com.dellivery.conversation.MessageSender;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.PaymentMode;
import com.dellivery.shipment.Shipment;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ContextSummaryServiceTest {

    private GeminiConversationService geminiConversationService;
    private ConversationSummaryAsyncService asyncSummaryService;
    private ObjectMapper objectMapper;
    private ContextSummaryService service;

    @BeforeEach
    void setUp() {
        geminiConversationService = mock(GeminiConversationService.class);
        asyncSummaryService = mock(ConversationSummaryAsyncService.class);
        objectMapper = new ObjectMapper();
        service = new ContextSummaryService(geminiConversationService, asyncSummaryService, objectMapper);
    }

    private Conversation createConversation(Long id, ConversationStatus status) {
        Shipment shipment = new Shipment(
                "AWB123456",
                "NDR-001",
                "TestBrand",
                "Asha R",
                "98XXXX1234",
                "560001",
                "Bengaluru",
                NdrReason.CUSTOMER_NOT_REACHABLE,
                PaymentMode.COD,
                BigDecimal.valueOf(999),
                Instant.now().minus(Duration.ofHours(6))
        );
        Conversation conversation = new Conversation("CONV-001", shipment, Language.EN);
        conversation.setStatus(status);
        if (id != null) {
            ReflectionTestUtils.setField(conversation, "id", id);
        }
        return conversation;
    }

    private List<Message> createMessages(Conversation c, int count) {
        List<Message> messages = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            MessageSender sender = (i % 2 == 1) ? MessageSender.CUSTOMER : MessageSender.AI_AGENT;
            String content = (sender == MessageSender.CUSTOMER)
                    ? "Turn " + i + " scrubbed customer msg"
                    : "Turn " + i + " assistant reply";
            messages.add(new Message(c, sender, content, false, ""));
        }
        return messages;
    }

    @Test
    void shouldNotSummarizeWhenAtOrBelowSlidingWindowSize() {
        Conversation c = createConversation(1L, ConversationStatus.WAITING_FOR_CUSTOMER);
        List<Message> msgs = createMessages(c, ContextSummaryService.SLIDING_WINDOW_SIZE);

        assertFalse(service.shouldSummarize(c, msgs, Instant.now()));
        service.summarizeIfNeeded(c, msgs, Instant.now());

        assertNull(c.getContextSummary());
        assertEquals(0, c.getSummarizedUpToCount());
        verifyNoInteractions(geminiConversationService);
        verifyNoInteractions(asyncSummaryService);
    }

    @Test
    void shouldSummarizeWhenAtLeastTenMessagesAndFourNewUnsummarized() {
        Conversation c = createConversation(2L, ConversationStatus.WAITING_FOR_CONFIRMATION);
        c.setSummarizedUpToCount(6);
        List<Message> msgs = createMessages(c, 10);

        assertTrue(service.shouldSummarize(c, msgs, Instant.now()));
    }

    @Test
    void shouldNotSummarizeWhenFewerThanFourNewUnsummarizedAndNoOtherTrigger() {
        Conversation c = createConversation(3L, ConversationStatus.WAITING_FOR_CUSTOMER);
        c.setSummarizedUpToCount(7);
        c.setLastCustomerReplyAt(Instant.now().minus(Duration.ofMinutes(15)));
        List<Message> msgs = createMessages(c, 10);

        assertFalse(service.shouldSummarize(c, msgs, Instant.now()));
    }

    @Test
    void shouldSummarizeWhenEscalatedEvenWithLessThanTenMessages() {
        Conversation c = createConversation(4L, ConversationStatus.ESCALATED);
        c.setLastRoutingReason("Repeated failed delivery");
        List<Message> msgs = createMessages(c, 7);

        Instant now = Instant.now();
        assertTrue(service.shouldSummarize(c, msgs, now));

        service.summarizeIfNeeded(c, msgs, now);
        assertEquals(1, c.getSummarizedUpToCount());
        assertTrue(c.getSummaryOpenIssue().contains("Escalated"));
        verifyNoInteractions(geminiConversationService);
    }

    @Test
    void shouldSummarizeWhenReplyGapExceedsTwoHours() {
        Conversation c = createConversation(5L, ConversationStatus.WAITING_FOR_CUSTOMER);
        Instant now = Instant.now();
        c.setLastCustomerReplyAt(now.minus(Duration.ofHours(3)));
        List<Message> msgs = createMessages(c, 8);

        assertTrue(service.shouldSummarize(c, msgs, now));
    }

    @Test
    void summarizeIfNeededPopulatesDeterministicStructuredFieldsAndValidJsonWithoutCallingGeminiSync() throws Exception {
        Conversation c = createConversation(10L, ConversationStatus.WAITING_FOR_CONFIRMATION);
        c.setPendingActionType("RESCHEDULE");
        c.setPendingDate(LocalDate.of(2026, 12, 25));
        c.setPendingSlot("evening");
        c.setCurrentIntent("RESCHEDULE");
        c.setLastSentiment("FRUSTRATED");
        List<Message> msgs = createMessages(c, 12);
        Instant now = Instant.now();

        service.summarizeIfNeeded(c, msgs, now);

        // Gemini MUST NEVER be called synchronously inside the transaction
        verifyNoInteractions(geminiConversationService);

        assertEquals(6, c.getSummarizedUpToCount());
        assertEquals(now, c.getContextSummaryUpdatedAt());
        assertNotNull(c.getContextSummary());
        assertEquals("2026-12-25", c.getSummaryPreferredDate());
        assertEquals("evening", c.getSummaryPreferredSlot());
        assertEquals("Awaiting confirmation for RESCHEDULE", c.getSummaryOpenIssue());
        assertEquals("FRUSTRATED", c.getSummaryCustomerTone());
        assertNotNull(c.getSummaryResolvedFacts());
        assertTrue(c.getSummaryResolvedFacts().contains("Turn 1 scrubbed customer msg"));

        assertNotNull(c.getSummaryJson());
        JsonNode json = objectMapper.readTree(c.getSummaryJson());
        assertEquals("2026-12-25", json.path("preferredDate").asText());
        assertEquals("evening", json.path("preferredSlot").asText());
        assertEquals("Awaiting confirmation for RESCHEDULE", json.path("openIssue").asText());
        assertEquals("FRUSTRATED", json.path("customerTone").asText());
        assertEquals("WAITING_FOR_CONFIRMATION", json.path("status").asText());
        assertEquals("RESCHEDULE", json.path("intent").asText());
        assertEquals(6, json.path("summarizedUpToCount").asInt());
        assertEquals(now.toString(), json.path("updatedAt").asText());

        verify(asyncSummaryService).scheduleRefinement(
                eq(10L),
                eq(6),
                isNull(),
                contains("CUSTOMER: Turn 1 scrubbed customer msg"),
                eq("WAITING_FOR_CONFIRMATION"),
                eq("RESCHEDULE"),
                eq("FRUSTRATED")
        );
    }

    @Test
    void formatSlidingWindowKeepsOnlyLastSixMessages() {
        Conversation c = createConversation(11L, ConversationStatus.WAITING_FOR_CUSTOMER);
        List<Message> msgs = createMessages(c, 10);

        String window = service.formatSlidingWindow(msgs);
        String[] lines = window.split("\\n");

        assertEquals(ContextSummaryService.SLIDING_WINDOW_SIZE, lines.length);
        assertFalse(window.contains("Turn 4 "));
        assertTrue(window.contains("Turn 5 "));
        assertTrue(window.contains("Turn 10 "));
    }

    @Test
    void asyncServiceRefinesSummaryOutsideTxAndSkipsStaleCutoff() throws Exception {
        ConversationRepository repo = mock(ConversationRepository.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        Executor directExecutor = Runnable::run;

        ConversationSummaryAsyncService realAsync = new ConversationSummaryAsyncService(
                geminiConversationService, repo, directExecutor, txManager, objectMapper
        );

        Conversation fresh = createConversation(20L, ConversationStatus.WAITING_FOR_CONFIRMATION);
        fresh.setSummarizedUpToCount(6);
        fresh.setSummaryPreferredDate("2026-12-25");
        fresh.setSummaryPreferredSlot("evening");
        fresh.setSummaryCustomerTone("CALM");
        when(repo.findById(20L)).thenReturn(Optional.of(fresh));
        when(geminiConversationService.refineSummaryWithGemini(any(), any(), any(), any(), any()))
                .thenReturn("- Customer prefers evening delivery on 2026-12-25");

        realAsync.scheduleRefinement(20L, 6, "prev", "CUSTOMER: pls evening", "WAITING_FOR_CONFIRMATION", "RESCHEDULE", "CALM");

        assertEquals("- Customer prefers evening delivery on 2026-12-25", fresh.getContextSummary());
        JsonNode updatedJson = objectMapper.readTree(fresh.getSummaryJson());
        assertEquals("- Customer prefers evening delivery on 2026-12-25", updatedJson.path("summaryText").asText());
        assertEquals("2026-12-25", updatedJson.path("preferredDate").asText());
        verify(repo).save(fresh);

        // Stale snapshot (summarizedUpToCount already moved past targetCutoff) must NOT overwrite
        Conversation newer = createConversation(21L, ConversationStatus.WAITING_FOR_CONFIRMATION);
        newer.setSummarizedUpToCount(10);
        newer.setContextSummary("Newer summary");
        when(repo.findById(21L)).thenReturn(Optional.of(newer));

        realAsync.refineAndPersist(21L, 6, "prev", "CUSTOMER: old", "WAITING_FOR_CONFIRMATION", "RESCHEDULE", "CALM");

        assertEquals("Newer summary", newer.getContextSummary());
        verify(repo, never()).save(newer);
    }
}
