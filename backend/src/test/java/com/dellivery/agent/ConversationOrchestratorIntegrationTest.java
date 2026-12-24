package com.dellivery.agent;

import com.dellivery.conversation.*;
import com.dellivery.rescue.AddressInput;
import com.dellivery.rescue.DeliveryDateValidator;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.PaymentMode;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.shipment.ShipmentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class ConversationOrchestratorIntegrationTest {

    @Autowired private ShipmentRepository shipmentRepository;
    @Autowired private ConversationRepository conversationRepository;
    @Autowired private ConversationOrchestrator orchestrator;
    @Autowired private DeliveryDateValidator dateValidator;

    private Conversation newTestConv(String awb, NdrReason reason) {
        Shipment s = shipmentRepository.save(new Shipment(
                awb, "NDR-" + awb, "TestBrand", "Test User", "******0001", "560034", "Bengaluru",
                reason, PaymentMode.COD, new BigDecimal("999"), Instant.now()));
        return conversationRepository.save(new Conversation("CONV-" + awb, s, Language.EN));
    }

    @Test
    void stopImmediatelyOptsOutAndBlocksFurtherReplies() {
        Conversation c = newTestConv("TEST-STOP-1", NdrReason.CUSTOMER_NOT_REACHABLE);
        orchestrator.sendInitialOutreach(c, Language.EN);

        var out = orchestrator.handleCustomerMessage(c, "Stop messaging me", Language.EN);
        assertEquals(ConversationStatus.OPTED_OUT, out.conversation().getStatus());
        assertEquals(ShipmentStatus.OPTED_OUT, out.conversation().getShipment().getShipmentStatus());
        assertTrue(out.conversation().isAiPaused());
        assertNotNull(out.decision());
        assertEquals(RoutingMethod.JAVA_RULE, out.decision().processingMethod());
        assertEquals("JAVA_RULE", out.decision().source());
    }

    @Test
    void oneTurnConfirmWhenCustomerAcceptsConcreteAgentOffer() {
        Conversation c = newTestConv("TEST-RESCHED-1", NdrReason.FUTURE_DELIVERY_REQUESTED);
        LocalDate offered = dateValidator.nextValidDate(LocalDate.now().plusDays(1));
        c.setPendingActionType("RESCHEDULE");
        c.setPendingDate(offered);
        c.setPendingSlot("evening");
        c.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
        conversationRepository.save(c);

        var out = orchestrator.handleCustomerMessage(c, "Yes, tomorrow evening works fine", Language.EN);
        assertEquals(ConversationStatus.RESOLVED, out.conversation().getStatus());
        assertEquals(ShipmentStatus.OUT_FOR_REATTEMPT, out.conversation().getShipment().getShipmentStatus());
    }

    @Test
    void addressRequestTriggersStructuredCardAndLocalUpdate() {
        Conversation c = newTestConv("TEST-ADDR-1", NdrReason.ADDRESS_ISSUE);
        var out = orchestrator.handleCustomerMessage(
                c, "My address is wrong, Flat 12 MG Road 560034", Language.EN);
        assertTrue(out.showAddressCard());
        assertEquals(ConversationStatus.COLLECTING_DETAILS, out.conversation().getStatus());

        var updated = orchestrator.handleStructuredAddress(
                c, new AddressInput("12", "MG Road", "Near Metro", "Bengaluru", "560001"));
        assertEquals(ConversationStatus.RESOLVED, updated.conversation().getStatus());
        assertEquals(ShipmentStatus.ADDRESS_UPDATED, updated.conversation().getShipment().getShipmentStatus());
    }

    @Test
    void angryMessageEscalatesAndPausesAi() {
        Conversation c = newTestConv("TEST-ANGRY-1", NdrReason.CUSTOMER_NOT_REACHABLE);
        var out = orchestrator.handleCustomerMessage(
                c, "I have called you ten times! Why haven't you delivered?", Language.EN);
        assertEquals(ConversationStatus.ESCALATED, out.conversation().getStatus());
        assertTrue(out.conversation().isAiPaused());
    }

    @Test
    void unserviceablePincodeIsRejected() {
        Conversation c = newTestConv("TEST-BADPIN-1", NdrReason.ADDRESS_ISSUE);
        assertThrows(IllegalArgumentException.class, () ->
                orchestrator.handleStructuredAddress(
                        c, new AddressInput("1", "Test Street", "Landmark", "Nowhere", "999999")));
    }

    @Test
    void prepaidTwoTurnFlowSwitchesPaymentMode() {
        Conversation c = newTestConv("TEST-PREPAID-1", NdrReason.COD_NOT_READY);
        var first = orchestrator.handleCustomerMessage(
                c, "I don't have cash right now, can I pay online?", Language.EN);
        assertEquals(ConversationStatus.WAITING_FOR_CONFIRMATION, first.conversation().getStatus());
        assertEquals("PREPAID_SWITCH", first.conversation().getPendingActionType());

        var second = orchestrator.handleCustomerMessage(c, "Yes proceed", Language.EN);
        assertEquals(ConversationStatus.WAITING_FOR_CUSTOMER, second.conversation().getStatus());
        assertEquals("PREPAID_LINK_SENT", second.conversation().getLastAction());
        assertEquals(PaymentMode.PREPAID, second.conversation().getShipment().getPaymentMode());
    }
}
