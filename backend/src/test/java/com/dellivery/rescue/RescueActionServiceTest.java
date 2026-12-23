package com.dellivery.rescue;

import com.dellivery.config.AppProperties;
import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.PaymentMode;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsDtos.TmsPincodeResult;
import com.dellivery.tms.TmsDtos.TmsWriteResult;
import com.dellivery.tms.TmsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RescueActionServiceTest {

    private TmsService tmsService;
    private ShipmentRepository shipmentRepository;
    private RescueOutcomeRepository outcomeRepository;
    private TimelineService timelineService;
    private DeliveryDateValidator dateValidator;
    private RescueActionService service;

    @BeforeEach
    void setUp() {
        tmsService = mock(TmsService.class);
        shipmentRepository = mock(ShipmentRepository.class);
        outcomeRepository = mock(RescueOutcomeRepository.class);
        timelineService = mock(TimelineService.class);
        dateValidator = mock(DeliveryDateValidator.class);

        AppProperties props = new AppProperties(
                new AppProperties.Cors("*"),
                new AppProperties.Jwt("secret", 24),
                new AppProperties.Tms("https://tms.example.test", "test-key", 30, false, 60000),
                new AppProperties.Gemini("", "", "", "", "", 0.8),
                new AppProperties.Rescue(180, 5, 60, 2, false),
                new AppProperties.Seed("a@b.c", "p", "c@d.e", "p")
        );
        service = new RescueActionService(
                tmsService, shipmentRepository, outcomeRepository, timelineService, dateValidator, props);

        LocalDate date = LocalDate.of(2026, 12, 24);
        when(dateValidator.validate(date, "evening"))
                .thenReturn(new DeliveryDateValidator.ValidationResult(
                        true, DeliveryDateValidator.ReasonCode.VALID, "ok", date, "evening"));
        when(outcomeRepository.findByShipmentId(any())).thenReturn(Optional.empty());
    }

    private Conversation codConversation(String pincode) {
        Shipment shipment = new Shipment(
                "DLV500", "NDR-500", "BrandA", "Test Customer", "***0000",
                pincode, "Lucknow", NdrReason.CUSTOMER_NOT_REACHABLE, PaymentMode.COD,
                BigDecimal.valueOf(999), Instant.now());
        return new Conversation("CONV-DLV500", shipment, Language.EN);
    }

    @Test
    void confirmReattemptAllowsCodWhenCodAvailableIsNull() {
        Conversation conv = codConversation("226087");
        LocalDate date = LocalDate.of(2026, 12, 24);
        when(tmsService.verifyPincode(conv.getShipment(), "226087"))
                .thenReturn(new TmsPincodeResult("226087", true, true, null, null, null));
        when(tmsService.executeReattempt(eq(conv.getShipment()), eq("CONV-DLV500"), any()))
                .thenReturn(new TmsWriteResult(true, false, "idem-1", "Reattempt scheduled", "LIVE"));

        TmsWriteResult res = service.confirmReattempt(conv, date, "evening");

        assertTrue(res.success());
        assertEquals(ConversationStatus.RESOLVED, conv.getStatus());
        verify(tmsService).executeReattempt(eq(conv.getShipment()), eq("CONV-DLV500"), any());
    }

    @Test
    void confirmReattemptBlocksCodWhenCodAvailableIsExplicitlyFalse() {
        Conversation conv = codConversation("226088");
        LocalDate date = LocalDate.of(2026, 12, 24);
        when(tmsService.verifyPincode(conv.getShipment(), "226088"))
                .thenReturn(new TmsPincodeResult("226088", true, true, "Lucknow", "UP", false));

        TmsWriteResult res = service.confirmReattempt(conv, date, "evening");

        assertFalse(res.success());
        assertEquals("COD_UNAVAILABLE", res.mode());
        verify(tmsService, never()).executeReattempt(any(), any(), any());
    }

    @Test
    void confirmReattemptRejectsWhenValidIsFalse() {
        Conversation conv = codConversation("226089");
        LocalDate date = LocalDate.of(2026, 12, 24);
        when(tmsService.verifyPincode(conv.getShipment(), "226089"))
                .thenReturn(new TmsPincodeResult("226089", false, true, null, null, null));

        TmsWriteResult res = service.confirmReattempt(conv, date, "evening");

        assertFalse(res.success());
        assertEquals("UNSERVICEABLE_PINCODE", res.mode());
        verify(tmsService, never()).executeReattempt(any(), any(), any());
    }

    @Test
    void confirmReattemptRejectsWhenServiceableIsFalse() {
        Conversation conv = codConversation("999999");
        LocalDate date = LocalDate.of(2026, 12, 24);
        when(tmsService.verifyPincode(conv.getShipment(), "999999"))
                .thenReturn(new TmsPincodeResult("999999", true, false, null, null, null));

        TmsWriteResult res = service.confirmReattempt(conv, date, "evening");

        assertFalse(res.success());
        assertEquals("UNSERVICEABLE_PINCODE", res.mode());
        verify(tmsService, never()).executeReattempt(any(), any(), any());
    }

    @Test
    void updateAddressRejectsWhenValidIsFalse() {
        Conversation conv = codConversation("226087");
        when(tmsService.verifyPincode(conv.getShipment(), "000001"))
                .thenReturn(new TmsPincodeResult("000001", false, true, null, null, null));

        assertThrows(IllegalArgumentException.class, () -> service.updateAddress(
                conv,
                new AddressInput("12", "MG Road", "Near Mall", "Lucknow", "000001")));
        verify(tmsService, never()).executeAddressUpdate(any(), any(), any());
    }
}
