package com.dellivery.agent;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationRepository;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.PaymentMode;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.tms.TmsDtos.TmsWriteResult;
import com.dellivery.tms.TmsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("dev")
class HybridRoutingTest {

    @Autowired
    private ConversationOrchestrator orchestrator;

    @Autowired
    private RoutingMetricsService metrics;

    @Autowired
    private ShipmentRepository shipmentRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @MockitoBean
    private TmsService tmsService;

    private Conversation freshConv(String prefix, NdrReason reason) {
        String awb = prefix + "-" + UUID.randomUUID().toString().substring(0, 6);
        when(tmsService.ensureEnriched(any())).thenAnswer(inv -> inv.getArgument(0));
        when(tmsService.executeReattempt(any(), anyString(), any()))
                .thenReturn(new TmsWriteResult(true, false, "K-RE", "OK", "MOCK"));
        when(tmsService.executeOptOut(any(), anyString()))
                .thenReturn(new TmsWriteResult(true, false, "K-OO", "OK", "MOCK"));
        Shipment s = shipmentRepository.save(new Shipment(
                awb, "NDR-" + awb, "TestBrand", "Customer", "******0000",
                "560034", "Bengaluru", reason, PaymentMode.COD, BigDecimal.valueOf(999), Instant.now()));
        return conversationRepository.save(new Conversation("CONV-" + awb, s, Language.EN));
    }

    @Test
    void stopRoutesViaJavaRuleAndBlocksActiveConversation() {
        Conversation c = freshConv("HYB-STOP", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);

        var out = orchestrator.handleCustomerMessage(c, "STOP", Language.EN);
        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals(ConversationStatus.OPTED_OUT, out.conversation().getStatus());
        assertTrue(out.conversation().isAiPaused());

        var after = orchestrator.handleCustomerMessage(c, "Tomorrow evening please", Language.EN);
        assertEquals(ConversationStatus.OPTED_OUT, after.conversation().getStatus());
        verify(tmsService, never()).executeReattempt(any(), anyString(), any());
    }

    @Test
    void interactiveButtonPayloadRoutesViaJavaRule() {
        Conversation c = freshConv("HYB-BTN", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);

        var out = orchestrator.handleCustomerMessage(c, "Tomorrow evening works", Language.EN, "ACTION:RESCHEDULE_TOMORROW_EVE");
        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals("RESCHEDULE", out.decision().intent());
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, out.conversation().getStatus());
        assertFalse(out.interactiveButtons().isEmpty());
    }

    @Test
    void thanksRoutesViaJavaRule() {
        Conversation c = freshConv("HYB-THX", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(c, "Thanks", Language.EN);
        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals("THANKS", out.decision().intent());
    }

    @Test
    void okWithoutPendingActionAsksClarificationNeverMutatesShipment() {
        Conversation c = freshConv("HYB-OK", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.handleCustomerMessage(c, "Hi", Language.EN);
        var out = orchestrator.handleCustomerMessage(c, "OK", Language.EN);

        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals("CLARIFY_AMBIGUOUS", out.decision().intent());
        assertEquals(ConversationStatus.WAITING_FOR_CUSTOMER, out.conversation().getStatus());
        verify(tmsService, never()).executeReattempt(any(), anyString(), any());
    }

    @Test
    void bareOkAfterStartOfferConfirmsImmediatelyInOneTurn() {
        Conversation c = freshConv("HYB-START-OK", NdrReason.CUSTOMER_NOT_REACHABLE);
        var offer = orchestrator.sendInitialOutreach(c, Language.EN);
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, offer.conversation().getStatus());

        var out = orchestrator.handleCustomerMessage(c, "ok", Language.EN);
        assertEquals("CONFIRM_PENDING", out.decision().intent());
        assertEquals(ConversationStatus.RESOLVED, out.conversation().getStatus());
        verify(tmsService, times(1)).executeReattempt(any(), anyString(), any());
    }

    @Test
    void soundsGoodAfterConfirmationQuestionConfirmsPendingAction() {
        Conversation c = freshConv("HYB-SG", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);

        var out = orchestrator.handleCustomerMessage(c, "Sounds good", Language.EN);
        assertEquals(RoutingMethod.DECISION_MODEL, out.decision().processingMethod());
        assertEquals("CONFIRM_PENDING", out.decision().intent());
        assertEquals(ConversationStatus.RESOLVED, out.conversation().getStatus());
    }

    @Test
    void refuseOrderAsksConfirmationBeforeRto() {
        Conversation c = freshConv("HYB-REF", NdrReason.CUSTOMER_REFUSED);
        var out = orchestrator.handleCustomerMessage(c, "I don't want it anymore", Language.EN);
        assertEquals(RoutingMethod.DECISION_MODEL, out.decision().processingMethod());
        assertEquals("REFUSE_DELIVERY", out.decision().intent());
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, out.conversation().getStatus());
        verify(tmsService, never()).executeRto(any(), anyString(), anyString());
    }

    @Test
    void courierComplaintAndBirthdayUrgencyRouteToGenerativeAiNotRto() {
        Conversation c = freshConv("HYB-BDAY", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(
                c,
                "I called the delivery man several times and asked him to wait 10 minutes, but he cancelled my order. It's for my daughter's birthday!",
                Language.EN
        );
        assertEquals(RoutingMethod.GENERATIVE_MODEL, out.decision().processingMethod());
        assertEquals("EMOTIONAL_COMPLAINT", out.decision().intent());
        assertEquals("HIGH", out.decision().urgency());
        assertTrue(out.replyMessage().getContent().toLowerCase().contains("birthday"));
        verify(tmsService, never()).executeRto(any(), anyString(), anyString());
    }

    @Test
    void deliveryManWastedTimeRoutesToGenerativeAi() {
        Conversation c = freshConv("HYB-WASTE", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(c, "Your delivery man wasted my time", Language.EN);
        assertEquals(RoutingMethod.GENERATIVE_MODEL, out.decision().processingMethod());
        assertTrue(out.decision().needsGenerativeAi());
    }

    @Test
    void multiRequestAddressAndTomorrowRoutesToGenerativeAiAndShowsCard() {
        Conversation c = freshConv("HYB-MULTI", NdrReason.ADDRESS_ISSUE);
        var out = orchestrator.handleCustomerMessage(c, "Please change my address and deliver tomorrow", Language.EN);
        assertEquals(RoutingMethod.GENERATIVE_MODEL, out.decision().processingMethod());
        assertTrue(out.showAddressCard());
        assertNotNull(out.conversation().getPendingDate());
    }

    @Test
    void conflictingIntentRoutesToGenerativeClarification() {
        Conversation c = freshConv("HYB-CONF", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(c, "Yes deliver tomorrow wait no cancel it", Language.EN);
        assertEquals(RoutingMethod.GENERATIVE_MODEL, out.decision().processingMethod());
        assertTrue(out.decision().ambiguous());
        verify(tmsService, never()).executeRto(any(), anyString(), anyString());
        verify(tmsService, never()).executeReattempt(any(), anyString(), any());
    }

    @Test
    void neverOrderedRoutesToCalmVerification() {
        Conversation c = freshConv("HYB-NOORD", NdrReason.CUSTOMER_REFUSED);
        var out = orchestrator.handleCustomerMessage(c, "I never ordered this", Language.EN);
        assertEquals(RoutingMethod.DECISION_MODEL, out.decision().processingMethod());
        assertEquals("ORDER_NOT_RECOGNIZED", out.decision().intent());
        verify(tmsService, never()).executeRto(any(), anyString(), anyString());
    }

    @Test
    void failedTmsWriteNeverClaimsSuccess() {
        Conversation c = freshConv("HYB-FAIL", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);
        when(tmsService.executeReattempt(any(), anyString(), any()))
                .thenThrow(new RuntimeException("TMS 503 unavailable"));

        var out = orchestrator.handleCustomerMessage(c, "Yes, tomorrow evening works fine", Language.EN);
        assertTrue(out.replyMessage().getContent().toLowerCase().contains("couldn't complete")
                || out.replyMessage().getContent().toLowerCase().contains("support team"));
        assertNotEquals(ConversationStatus.RESOLVED, out.conversation().getStatus());
    }

    @Test
    void routingMetricsTracksAllThreeTiers() {
        metrics.reset();
        Conversation c = freshConv("HYB-MET", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.handleCustomerMessage(c, "Hi", Language.EN);
        orchestrator.handleCustomerMessage(c, "My daughter needs this for her birthday tomorrow", Language.EN);
        orchestrator.handleCustomerMessage(c, "I never ordered this", Language.EN);

        var snap = metrics.snapshot();
        assertTrue(((Long) snap.get("javaOnlyCount")) >= 1);
        assertTrue(((Long) snap.get("generativeModelCalls")) >= 1);
        assertTrue(((Long) snap.get("decisionModelCalls")) >= 1);
    }

    @Test
    void followUpQuestionAboutPriorRescheduleRoutesToGenerativeAi() {
        Conversation c = freshConv("HYB-FOLLOWUP", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);

        var out = orchestrator.handleCustomerMessage(
                c, "but you said you have reschediled the delivery to tomottow evening?", Language.EN);
        assertEquals(RoutingMethod.GENERATIVE_MODEL, out.decision().processingMethod());
        assertEquals("OPEN_CONVERSATION", out.decision().intent());
        assertTrue(out.decision().needsGenerativeAi());
    }

    @Test
    void simpleNoDeclinesPendingActionViaGenerativeAi() {
        Conversation c = freshConv("HYB-NO", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.handleCustomerMessage(c, "I want to cancel this order", Language.EN, "ACTION:CANCEL_RTO");
        assertEquals("RTO_CONFIRM", c.getPendingActionType());

        var out = orchestrator.handleCustomerMessage(c, "no", Language.EN);
        assertEquals(RoutingMethod.GENERATIVE_MODEL, out.decision().processingMethod());
        assertNull(out.conversation().getPendingActionType());
        assertEquals(ConversationStatus.WAITING_FOR_CUSTOMER, out.conversation().getStatus());
        verify(tmsService, never()).executeRto(any(), anyString(), anyString());
    }

    @Test
    void okByeDoesNotTriggerConfirmPendingOrTmsMutation() {
        Conversation c = freshConv("HYB-BYE", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, c.getStatus());

        var out = orchestrator.handleCustomerMessage(c, "ok bye", Language.EN);
        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals("GOODBYE", out.decision().intent());
        verify(tmsService, never()).executeReattempt(any(), anyString(), any());
    }

    @Test
    void prepaidSwitchReturnsPaymentLinkAndStaysWaitingForCustomer() {
        Conversation c = freshConv("HYB-PREPAID", NdrReason.CUSTOMER_NOT_REACHABLE);
        when(tmsService.executePrepaidSwitch(any(), anyString()))
                .thenReturn(new TmsWriteResult(true, false, "K-PP", "PREPAID_PENDING", "MOCK",
                        "https://pay.dellivery.example/TEST-PREPAID"));

        orchestrator.handleCustomerMessage(c, "Switch to online prepaid payment", Language.EN, "ACTION:SWITCH_PREPAID");
        assertEquals("PREPAID_SWITCH", c.getPendingActionType());

        var out = orchestrator.handleCustomerMessage(c, "ok", Language.EN);
        assertEquals(ConversationStatus.WAITING_FOR_CUSTOMER, out.conversation().getStatus());
        assertEquals("PREPAID_LINK_SENT", out.conversation().getLastAction());
        assertTrue(out.replyMessage().getContent().contains("Prepaid Pending"));
        assertTrue(out.replyMessage().getContent().contains("https://pay.dellivery.example/TEST-PREPAID"));
    }

    @Test
    void initialOutreachForAddressIssueRequestsStructuredCard() {
        Conversation c = freshConv("HYB-START-ADDR", NdrReason.ADDRESS_ISSUE);
        var out = orchestrator.sendInitialOutreach(c, null);
        assertTrue(out.showAddressCard());
        assertEquals(ConversationStatus.COLLECTING_DETAILS, out.conversation().getStatus());
        assertEquals("ADDRESS_UPDATE", out.conversation().getPendingActionType());
    }

    @Test
    void initialOutreachForCustomerRefusedDoesNotSetPendingReschedule() {
        Conversation c = freshConv("HYB-START-REF", NdrReason.CUSTOMER_REFUSED);
        var out = orchestrator.sendInitialOutreach(c, null);
        assertFalse(out.showAddressCard());
        assertEquals(ConversationStatus.WAITING_FOR_CUSTOMER, out.conversation().getStatus());
        assertNull(out.conversation().getPendingActionType());
        assertTrue(out.replyMessage().getContent().contains("RTO"));
        assertTrue(out.replyMessage().getContent().toLowerCase().contains("reschedule"));
    }

    @Test
    void bareOkWithoutPendingActionReturnsClarifyAmbiguousNotDefaultMenu() {
        Conversation c = freshConv("HYB-CLARIFY", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(c, "ok", Language.EN);
        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals("CLARIFY_AMBIGUOUS", out.decision().intent());
        assertTrue(out.replyMessage().getContent().toLowerCase().contains("how would you like to proceed"));
        assertFalse(out.replyMessage().getContent().toLowerCase().contains("how can i help with shipment"));
    }

    @Test
    void callAHumanEscalatesAndPausesAi() {
        Conversation c = freshConv("HYB-CALL-HUMAN", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(c, "call a human", Language.EN);
        assertEquals("REQUEST_HUMAN", out.decision().intent());
        assertTrue(out.decision().requiresHumanHandover());
        assertEquals(ConversationStatus.ESCALATED, out.conversation().getStatus());
        assertTrue(out.conversation().isAiPaused());
    }

    @Test
    void questionAskingToConnectHumanIsNotHijackedByOpenConversation() {
        Conversation c = freshConv("HYB-Q-HUMAN", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(c, "can you connect me to a human agent?", Language.EN);
        assertEquals("REQUEST_HUMAN", out.decision().intent());
        assertTrue(out.decision().requiresHumanHandover());
        assertEquals(ConversationStatus.ESCALATED, out.conversation().getStatus());
        assertTrue(out.conversation().isAiPaused());
    }

    @Test
    void codNotReadyOutreachSwitchesToPrepaidOfferWhenCustomerAsksOnline() {
        Conversation c = freshConv("HYB-COD-PP", NdrReason.COD_NOT_READY);
        orchestrator.sendInitialOutreach(c, Language.EN);

        var out = orchestrator.handleCustomerMessage(c, "yes, online payment", Language.EN);
        assertEquals("SWITCH_TO_PREPAID", out.decision().intent());
        assertEquals("PREPAID_SWITCH", out.conversation().getPendingActionType());
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, out.conversation().getStatus());
        verify(tmsService, never()).executeReattempt(any(), anyString(), any());
    }

    @Test
    void repeatedTmsSlotRejectionStopsLoopAndClearsPendingAction() {
        Conversation c = freshConv("HYB-SLOT-LOOP", NdrReason.FUTURE_DELIVERY_REQUESTED);
        orchestrator.sendInitialOutreach(c, Language.EN);
        when(tmsService.executeReattempt(any(), anyString(), any()))
                .thenReturn(new TmsWriteResult(false, false, "K-409", "slot capacity full", "CONFLICT_409"));

        var first = orchestrator.handleCustomerMessage(c, "ok", Language.EN);
        assertEquals("TMS_SLOT_REJECTED_ALT_OFFERED", first.conversation().getLastAction());
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, first.conversation().getStatus());
        assertEquals("RESCHEDULE", first.conversation().getPendingActionType());

        var second = orchestrator.handleCustomerMessage(c, "ok go on", Language.EN);
        assertEquals("TMS_SLOT_REJECTED_MAX_RETRIES", second.conversation().getLastAction());
        assertEquals(ConversationStatus.WAITING_FOR_CUSTOMER, second.conversation().getStatus());
        assertNull(second.conversation().getPendingActionType());
        assertTrue(second.replyMessage().getContent().toLowerCase().contains("support team")
                || second.replyMessage().getContent().toLowerCase().contains("couldn't complete"));
        assertTrue(second.interactiveButtons().stream().anyMatch(b -> "ACTION:TALK_TO_HUMAN".equals(b.get("payload"))));
        assertFalse(second.interactiveButtons().stream().anyMatch(b -> "ACTION:PICK_RESCHEDULE_SLOT".equals(b.get("payload"))));
    }

    @Test
    void whatsappRescheduleButtonOpensSlotPickerAndSelectsSlot() {
        Conversation c = freshConv("HYB-WA-BTN", NdrReason.FUTURE_DELIVERY_REQUESTED);
        var picker = orchestrator.handleCustomerMessage(c, "Reschedule delivery", Language.EN, "ACTION:PICK_RESCHEDULE_SLOT");
        assertEquals(RoutingMethod.JAVA_RULE, picker.decision().processingMethod());
        assertEquals("SHOW_SLOT_PICKER", picker.conversation().getLastAction());
        assertTrue(picker.interactiveButtons().stream().anyMatch(b -> "ACTION:RESCHEDULE_SLOT:morning".equals(b.get("payload"))));
        assertTrue(picker.interactiveButtons().stream().anyMatch(b -> "ACTION:RESCHEDULE_SLOT:afternoon".equals(b.get("payload"))));
        assertTrue(picker.interactiveButtons().stream().anyMatch(b -> "ACTION:RESCHEDULE_SLOT:evening".equals(b.get("payload"))));

        var chosen = orchestrator.handleCustomerMessage(c, "Morning slot", Language.EN, "ACTION:RESCHEDULE_SLOT:morning");
        assertEquals(RoutingMethod.JAVA_RULE, chosen.decision().processingMethod());
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, chosen.conversation().getStatus());
        assertEquals("RESCHEDULE", chosen.conversation().getPendingActionType());
        assertEquals("morning", chosen.conversation().getPendingSlot());
        assertTrue(chosen.interactiveButtons().stream().anyMatch(b -> "ACTION:CONFIRM_PENDING".equals(b.get("payload"))));
    }
}
