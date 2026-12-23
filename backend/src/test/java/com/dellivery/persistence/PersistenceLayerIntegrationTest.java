package com.dellivery.persistence;

import com.dellivery.agent.ConversationOrchestrator;
import com.dellivery.analytics.AnalyticsService;
import com.dellivery.conversation.*;
import com.dellivery.rescue.RescueOutcome;
import com.dellivery.rescue.RescueOutcomeRepository;
import com.dellivery.shipment.*;
import com.dellivery.timeline.ShipmentEvent;
import com.dellivery.timeline.ShipmentEventRepository;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.*;
import com.dellivery.tms.TmsDtos.TmsReattemptRequest;
import com.dellivery.tms.TmsDtos.TmsShipmentDetail;
import com.dellivery.tms.TmsDtos.TmsWriteResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Verifies Flyway-managed schema (V1 + V2, Hibernate validate), entity relationships,
 * duplicate constraints, message ordering, enriched metadata, idempotency uniqueness,
 * TMS timeout/lost-response reconciliation, and SQL analytics aggregations.
 */
@SpringBootTest
@Transactional
class PersistenceLayerIntegrationTest {

    @Autowired private ShipmentRepository shipmentRepository;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private MessageRepository messageRepository;
    @Autowired private ShipmentEventRepository eventRepository;
    @Autowired private TimelineService timelineService;
    @Autowired private IdempotencyService idempotencyService;
    @Autowired private IdempotencyRecordRepository idempotencyRepository;
    @Autowired private RescueOutcomeRepository outcomeRepository;
    @Autowired private AnalyticsService analyticsService;
    @Autowired private ConversationOrchestrator orchestrator;
    @Autowired private TmsService tmsService;

    @MockitoBean
    private TmsClient tmsClient;

    private Shipment shipment;
    private Conversation conversation;

    @BeforeEach
    void setUp() {
        when(tmsClient.isLive()).thenReturn(true);
        shipment = shipmentRepository.save(new Shipment(
                "AWB-PG-1001", "NDR-PG-1001", "TestBrand",
                "Aarav", "+91******1234", "560038", "Bengaluru",
                NdrReason.CUSTOMER_NOT_REACHABLE, PaymentMode.COD,
                BigDecimal.valueOf(1299), Instant.now()));
        conversation = conversationRepository.save(
                new Conversation("CONV-AWB-PG-1001", shipment, Language.EN));
    }

    @Test
    void duplicateConversationForSameShipmentIsRejectedByConstraint() {
        Conversation dup = new Conversation("CONV-AWB-PG-DUP", shipment, Language.EN);
        assertThrows(DataIntegrityViolationException.class, () -> {
            conversationRepository.saveAndFlush(dup);
        });
    }

    @Test
    void messagesPersistInChronologicalOrderWithRoutingMetadata() {
        messageRepository.save(new Message(
                conversation, MessageSender.AI_AGENT, "Deliver tomorrow evening?",
                false, "", MessageType.TEXT, null, "INITIAL_OFFER", "CALM", "JAVA_RULE"));
        messageRepository.save(new Message(
                conversation, MessageSender.CUSTOMER, "Yes, tomorrow",
                false, "", MessageType.INTERACTIVE_BUTTON, "BTN_CONFIRM_REATTEMPT",
                null, null, null));

        List<Message> ordered = messageRepository.findByConversationIdOrderByCreatedAtAsc(conversation.getId());
        assertEquals(2, ordered.size());
        assertEquals(MessageType.TEXT, ordered.get(0).getMessageType());
        assertEquals("JAVA_RULE", ordered.get(0).getProcessingMethod());
        assertEquals("INITIAL_OFFER", ordered.get(0).getDetectedIntent());
        assertEquals(MessageType.INTERACTIVE_BUTTON, ordered.get(1).getMessageType());
        assertEquals("BTN_CONFIRM_REATTEMPT", ordered.get(1).getSelectedPayload());
    }

    @Test
    void shipmentEventsPersistConversationLinkAwbStatusAndSource() {
        ShipmentEvent saved = timelineService.record(
                shipment, conversation, ShipmentEventType.REATTEMPT_SCHEDULED,
                "Reattempt booked via TMS", "CONFIRMED", "TMS", "KEY-123");

        assertNotNull(saved.getId());
        List<ShipmentEvent> byAwb = timelineService.listForAwb("AWB-PG-1001");
        assertEquals(1, byAwb.size());
        assertEquals("AWB-PG-1001", byAwb.get(0).getAwb());
        assertEquals(conversation.getId(), byAwb.get(0).getConversation().getId());
        assertEquals("CONFIRMED", byAwb.get(0).getEventStatus());
        assertEquals("TMS", byAwb.get(0).getSource());
        assertEquals("KEY-123", byAwb.get(0).getExternalReference());
    }

    @Test
    void idempotencyKeyMustBeUnique() {
        idempotencyRepository.saveAndFlush(new IdempotencyRecord(
                "RESCHEDULE-UNIQUE-KEY", "RESCHEDULE", shipment, "abc123", IdempotencyStatus.IN_PROGRESS));
        IdempotencyRecord dup = new IdempotencyRecord(
                "RESCHEDULE-UNIQUE-KEY", "RESCHEDULE", shipment, "abc123", IdempotencyStatus.IN_PROGRESS);
        assertThrows(DataIntegrityViolationException.class, () -> {
            idempotencyRepository.saveAndFlush(dup);
        });
    }

    @Test
    void duplicateTmsWriteIsBlockedWhenAlreadyCompleted() {
        when(tmsClient.postReattempt(anyString(), any(), anyString()))
                .thenReturn(new TmsWriteResult(true, false, "K1", "Booked", "LIVE"));

        TmsReattemptRequest req = new TmsReattemptRequest(LocalDate.now().plusDays(1), "evening", "ok");
        TmsWriteResult first = tmsService.executeReattempt(shipment, conversation.getConversationCode(), req);
        TmsWriteResult second = tmsService.executeReattempt(shipment, conversation.getConversationCode(), req);

        assertTrue(first.success());
        assertFalse(first.deduplicated());
        assertTrue(second.success());
        assertTrue(second.deduplicated());
        assertTrue(second.message().contains("Duplicate prevented"));
    }

    @Test
    void tmsTimeoutMarksRecordUncertainAndReconcilesBeforeRetry() {
        TmsReattemptRequest req = new TmsReattemptRequest(LocalDate.now().plusDays(1), "morning", "wait");

        // First call times out after possibly landing in TMS
        when(tmsClient.postReattempt(anyString(), any(), anyString()))
                .thenThrow(new ResourceAccessException("Read timed out"));

        TmsWriteResult first = tmsService.executeReattempt(shipment, conversation.getConversationCode(), req);
        assertFalse(first.success());

        String key = first.idempotencyKey();
        assertTrue(key.startsWith(idempotencyService.buildKey("RESCHEDULE", conversation.getConversationCode(), shipment.getAwb())));
        assertTrue(key.endsWith(req.date() + "-" + req.slot()));
        IdempotencyRecord rec = idempotencyService.findExisting(key).orElseThrow();
        assertEquals(IdempotencyStatus.UNCERTAIN, rec.getStatus());
        assertNotNull(rec.getRequestHash());

        // Second call reconciles via fetchShipment — discovers it actually landed!
        when(tmsClient.fetchShipment(shipment.getAwb()))
                .thenReturn(new TmsShipmentDetail(shipment.getAwb(), "NDR-PG-1001", "OUT_FOR_REATTEMPT",
                        "COD", BigDecimal.valueOf(1299), null, false, List.of()));

        TmsWriteResult reconciled = tmsService.executeReattempt(shipment, conversation.getConversationCode(), req);
        assertTrue(reconciled.success());
        assertTrue(reconciled.deduplicated());
        assertEquals(IdempotencyStatus.COMPLETED, idempotencyService.findExisting(key).orElseThrow().getStatus());
    }

    @Test
    void stopMessagePersistsSystemEventAndUpdatesConversationState() {
        when(tmsClient.postOptOut(anyString(), anyString()))
                .thenReturn(new TmsWriteResult(true, false, "OPT-KEY", "Opt-out synced", "LIVE"));

        ConversationOrchestrator.OrchestrationOutcome out =
                orchestrator.handleCustomerMessage(conversation, "STOP", Language.EN);

        assertEquals(ConversationStatus.OPTED_OUT, out.conversation().getStatus());
        assertTrue(out.conversation().isAiPaused());
        assertEquals("JAVA_RULE", out.conversation().getLastProcessingMethod());
        assertNotNull(out.replyMessage());
        assertEquals(MessageSender.SYSTEM, out.replyMessage().getSender());
        assertEquals(MessageType.SYSTEM_EVENT, out.replyMessage().getMessageType());
        assertEquals("OPT_OUT", out.replyMessage().getDetectedIntent());
    }

    @Test
    void sqlAnalyticsAggregatesRescuesAndResolutionTimesAccurately() {
        // Isolate analytics assertions from seeded/prior test rows (rolled back by @Transactional)
        outcomeRepository.deleteAll();
        idempotencyRepository.deleteAll();
        eventRepository.deleteAll();
        messageRepository.deleteAll();
        conversationRepository.deleteAll();
        shipmentRepository.deleteAll();
        shipmentRepository.flush();

        shipment = shipmentRepository.save(new Shipment(
                "AWB-PG-1001", "NDR-PG-1001", "TestBrand",
                "Aarav", "+91******1234", "560038", "Bengaluru",
                NdrReason.CUSTOMER_NOT_REACHABLE, PaymentMode.COD,
                BigDecimal.valueOf(1299), Instant.now()));
        conversation = conversationRepository.save(
                new Conversation("CONV-AWB-PG-1001", shipment, Language.EN));

        Shipment s2 = shipmentRepository.save(new Shipment(
                "AWB-PG-1002", "NDR-PG-1002", "TestBrand",
                "Priya", "+91******5678", "560001", "Bengaluru",
                NdrReason.COD_NOT_READY, PaymentMode.COD,
                BigDecimal.valueOf(900), Instant.now()));
        s2.setShipmentStatus(ShipmentStatus.RTO_CONFIRMED);
        shipmentRepository.save(s2);
        Conversation c2 = conversationRepository.save(new Conversation("CONV-AWB-PG-1002", s2, Language.HI));

        shipment.setShipmentStatus(ShipmentStatus.OUT_FOR_REATTEMPT);
        shipmentRepository.save(shipment);
        conversation.setLastOutboundAt(Instant.now());
        conversation.setLastCustomerReplyAt(Instant.now());
        conversationRepository.save(conversation);

        outcomeRepository.save(new RescueOutcome(
                shipment, conversation, "RESCHEDULED_REATTEMPT", true, "JAVA_RULE", 120,
                BigDecimal.valueOf(0.0012), 12, 175));
        outcomeRepository.save(new RescueOutcome(
                s2, c2, "RTO_CONFIRMED", false, "DECISION_MODEL", 240,
                BigDecimal.valueOf(0.0020), 12, 0));

        Map<String, Object> summary = analyticsService.summary();
        assertEquals(2L, summary.get("totalNdr"));
        assertEquals(1L, summary.get("customersContacted"));
        assertEquals(1L, summary.get("customersReached"));
        assertEquals(1L, summary.get("rescuedShipments"));
        assertEquals(1L, summary.get("rtoConfirmations"));
        assertEquals(1L, summary.get("successfulReattempts"));
        assertEquals(50.0, summary.get("rescueRatePercent"));
        assertEquals(180.0, summary.get("avgResolutionSeconds"));
        assertEquals(240L, summary.get("medianResolutionSeconds"));
        assertEquals(24.0, summary.get("estimatedCostPerRescueInr"));
        assertEquals(175L, summary.get("estimatedRtoSavingsInr"));
    }
}
