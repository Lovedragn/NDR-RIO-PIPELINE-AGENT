package com.dellivery.tms;

import com.dellivery.conversation.ConversationRepository;
import com.dellivery.safety.PiiProtectionService;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.PaymentMode;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsDtos.TmsAddress;
import com.dellivery.tms.TmsDtos.TmsNextAttempt;
import com.dellivery.tms.TmsDtos.TmsPincodeResult;
import com.dellivery.tms.TmsDtos.TmsReattemptRequest;
import com.dellivery.tms.TmsDtos.TmsShipmentDetail;
import com.dellivery.tms.TmsDtos.TmsWriteResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TmsServiceTest {

    private TmsClient tmsClient;
    private IdempotencyService idempotencyService;
    private ShipmentRepository shipmentRepository;
    private ConversationRepository conversationRepository;
    private TimelineService timelineService;
    private PiiProtectionService piiProtectionService;
    private TmsService tmsService;

    @BeforeEach
    void setUp() {
        tmsClient = mock(TmsClient.class);
        idempotencyService = mock(IdempotencyService.class);
        shipmentRepository = mock(ShipmentRepository.class);
        conversationRepository = mock(ConversationRepository.class);
        timelineService = mock(TimelineService.class);
        piiProtectionService = mock(PiiProtectionService.class);
        when(tmsClient.isLive()).thenReturn(true);
        tmsService = new TmsService(
                tmsClient,
                idempotencyService,
                shipmentRepository,
                conversationRepository,
                timelineService,
                piiProtectionService
        );
    }

    private Shipment sampleShipment(String awb, String pincode) {
        return new Shipment(
                awb,
                "NDR-1",
                "BrandA",
                "Test Customer",
                "***0000",
                pincode,
                "Lucknow",
                NdrReason.CUSTOMER_NOT_REACHABLE,
                PaymentMode.COD,
                BigDecimal.valueOf(799),
                Instant.now()
        );
    }

    private IdempotencyRecord uncertainRecord(String key, String opType, Shipment shipment) {
        return new IdempotencyRecord(key, opType, shipment, "hash-1", IdempotencyStatus.UNCERTAIN);
    }

    @Test
    void verifyPincodeOmitsNullCityFromTimelineDescription() {
        Shipment shipment = sampleShipment("DLV100", "226087");
        when(tmsClient.checkPincode("226087"))
                .thenReturn(new TmsPincodeResult("226087", true, true, null, null, null));

        TmsPincodeResult result = tmsService.verifyPincode(shipment, "226087");

        assertTrue(result.isValidAndServiceable());
        assertFalse(result.isCodBlocked());
        assertNull(result.codAvailable());

        ArgumentCaptor<String> descCaptor = ArgumentCaptor.forClass(String.class);
        verify(timelineService).record(eq(shipment), eq(ShipmentEventType.PINCODE_CHECKED), descCaptor.capture());
        assertEquals("Pincode 226087 serviceable=true", descCaptor.getValue());
        assertFalse(descCaptor.getValue().contains("null"));
    }

    @Test
    void reconcileUncertainPrepaidSwitchAcceptsPrepaidPending() {
        Shipment shipment = sampleShipment("DLV101", "226087");
        String key = "PREPAID_SWITCH-CONV-DLV101-DLV101";
        IdempotencyRecord record = uncertainRecord(key, "PREPAID_SWITCH", shipment);
        when(idempotencyService.buildKey("PREPAID_SWITCH", "CONV-DLV101", "DLV101")).thenReturn(key);
        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findExisting(key)).thenReturn(Optional.of(record));
        when(tmsClient.fetchShipment("DLV101")).thenReturn(new TmsShipmentDetail(
                "DLV101", "BrandA", "NDR", "PREPAID_PENDING",
                BigDecimal.valueOf(799), null, false, List.of(),
                "https://pay.dellivery.example/DLV101", null));

        TmsWriteResult res = tmsService.executePrepaidSwitch(shipment, "CONV-DLV101");

        assertTrue(res.success());
        assertTrue(res.deduplicated());
        verify(idempotencyService).complete(eq(record), eq("DLV101"), any());
    }

    @Test
    void reconcileUncertainOptOutChecksOptedOutFlagInsteadOfStatus() {
        Shipment shipment = sampleShipment("DLV102", "226087");
        String key = "OPT_OUT-CONV-DLV102-DLV102";
        IdempotencyRecord record = uncertainRecord(key, "OPT_OUT", shipment);
        when(idempotencyService.buildKey("OPT_OUT", "CONV-DLV102", "DLV102")).thenReturn(key);
        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findExisting(key)).thenReturn(Optional.of(record));
        when(tmsClient.fetchShipment("DLV102")).thenReturn(new TmsShipmentDetail(
                "DLV102", "BrandA", "NDR", "COD",
                BigDecimal.valueOf(799), null, true, List.of()));

        TmsWriteResult res = tmsService.executeOptOut(shipment, "CONV-DLV102");

        assertTrue(res.success());
        assertTrue(res.deduplicated());
        verify(idempotencyService).complete(eq(record), eq("DLV102"), any());
    }

    @Test
    void reconcileUncertainAddressUpdateMatchesCustomerPincodeWhenStatusPreserved() {
        Shipment shipment = sampleShipment("DLV103", "226087");
        String baseKey = "ADDRESS_UPDATE-CONV-DLV103-DLV103";
        IdempotencyRecord record = uncertainRecord(baseKey, "ADDRESS_UPDATE", shipment);
        when(idempotencyService.buildKey("ADDRESS_UPDATE", "CONV-DLV103", "DLV103")).thenReturn(baseKey);
        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findExisting(baseKey)).thenReturn(Optional.of(record));
        when(tmsClient.fetchShipment("DLV103")).thenReturn(new TmsShipmentDetail(
                "DLV103", "BrandA", "NDR", "COD",
                BigDecimal.valueOf(799),
                new TmsAddress("12 MG Road", "Near Metro", "Lucknow", "226087"),
                false, List.of()));

        TmsWriteResult res = tmsService.executeAddressUpdate(
                shipment, "CONV-DLV103",
                new TmsDtos.TmsAddressRequest("12 MG Road", "Near Metro", "Lucknow", "226087"));

        assertTrue(res.success());
        assertTrue(res.deduplicated());
        verify(idempotencyService).complete(eq(record), eq("DLV103"), any());
    }

    @Test
    void reconcileUncertainAddressUpdateRemainsUncertainWhenPincodeDiffers() {
        Shipment shipment = sampleShipment("DLV104", "226087");
        String baseKey = "ADDRESS_UPDATE-CONV-DLV104-DLV104";
        IdempotencyRecord record = uncertainRecord(baseKey, "ADDRESS_UPDATE", shipment);
        when(idempotencyService.buildKey("ADDRESS_UPDATE", "CONV-DLV104", "DLV104")).thenReturn(baseKey);
        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findExisting(baseKey)).thenReturn(Optional.of(record));
        when(tmsClient.fetchShipment("DLV104")).thenReturn(new TmsShipmentDetail(
                "DLV104", "BrandA", "NDR", "COD",
                BigDecimal.valueOf(799),
                new TmsAddress("12 Old Road", null, "Lucknow", "226001"),
                false, List.of()));

        TmsWriteResult res = tmsService.executeAddressUpdate(
                shipment, "CONV-DLV104",
                new TmsDtos.TmsAddressRequest("12 MG Road", "Near Metro", "Lucknow", "226087"));

        assertFalse(res.success());
        verify(idempotencyService, never()).complete(any(), any(), any());
    }

    @Test
    void reconcileUncertainRescheduleMatchesNextAttemptEvenWhenStatusUnchanged() {
        Shipment shipment = sampleShipment("DLV105", "226087");
        LocalDate targetDate = LocalDate.of(2026, 12, 24);
        String baseKey = "RESCHEDULE-CONV-DLV105-DLV105";
        String fullKey = baseKey + "-" + targetDate + "-evening";
        IdempotencyRecord record = uncertainRecord(fullKey, "RESCHEDULE", shipment);
        when(idempotencyService.buildKey("RESCHEDULE", "CONV-DLV105", "DLV105")).thenReturn(baseKey);
        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findExisting(fullKey)).thenReturn(Optional.of(record));
        when(tmsClient.fetchShipment("DLV105")).thenReturn(new TmsShipmentDetail(
                "DLV105", "BrandA", "NDR", "COD",
                BigDecimal.valueOf(799), null, false, List.of(), null,
                new TmsNextAttempt(targetDate, "evening")));

        TmsWriteResult res = tmsService.executeReattempt(
                shipment, "CONV-DLV105",
                new TmsReattemptRequest(targetDate, "evening", "Customer confirmed"));

        assertTrue(res.success());
        assertTrue(res.deduplicated());
        verify(idempotencyService).complete(eq(record), eq("DLV105"), any());
    }

    @Test
    void reconcileUncertainRescheduleRemainsUncertainWithoutStatusOrNextAttempt() {
        Shipment shipment = sampleShipment("DLV106", "226087");
        LocalDate targetDate = LocalDate.of(2026, 12, 24);
        String baseKey = "RESCHEDULE-CONV-DLV106-DLV106";
        String fullKey = baseKey + "-" + targetDate + "-evening";
        IdempotencyRecord record = uncertainRecord(fullKey, "RESCHEDULE", shipment);
        when(idempotencyService.buildKey("RESCHEDULE", "CONV-DLV106", "DLV106")).thenReturn(baseKey);
        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findExisting(fullKey)).thenReturn(Optional.of(record));
        when(tmsClient.fetchShipment("DLV106")).thenReturn(new TmsShipmentDetail(
                "DLV106", "BrandA", "NDR", "COD",
                BigDecimal.valueOf(799), null, false, List.of(), null, null));

        TmsWriteResult res = tmsService.executeReattempt(
                shipment, "CONV-DLV106",
                new TmsReattemptRequest(targetDate, "evening", "Customer confirmed"));

        assertFalse(res.success());
        verify(idempotencyService, never()).complete(any(), any(), any());
    }

    @Test
    void ingestNdrPreservesPreferredLanguageAndDefaultsNullToEnglish() {
        when(shipmentRepository.findByAwb(any())).thenReturn(Optional.empty());
        when(shipmentRepository.existsByNdrId(any())).thenReturn(false);
        when(shipmentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(piiProtectionService.maskPhoneForLog(any())).thenReturn("******0000");

        tmsService.ingestNdr("NDR-TA", "DLV-TA", "Bombay Shaving Co", "CUSTOMER_NOT_REACHABLE",
                "COD", BigDecimal.valueOf(949), "Pooja Sharma", "9676579125", "600096", "Chennai",
                Instant.now(), "ta");
        tmsService.ingestNdr("NDR-HI", "DLV-HI", "Snitch", "CUSTOMER_NOT_REACHABLE",
                "COD", BigDecimal.valueOf(949), "Sneha Rao", "9666897381", "226069", "Lucknow",
                Instant.now(), "hi");
        tmsService.ingestNdr("NDR-NULL", "DLV-NULL", "boAt", "FUTURE_DELIVERY_REQUESTED",
                "COD", BigDecimal.valueOf(1199), "Rahul Singh", "9619178743", "600018", "Chennai",
                Instant.now(), null);

        ArgumentCaptor<com.dellivery.conversation.Conversation> captor =
                ArgumentCaptor.forClass(com.dellivery.conversation.Conversation.class);
        verify(conversationRepository, times(3)).save(captor.capture());

        var saved = captor.getAllValues();
        assertEquals(com.dellivery.conversation.Language.TA, saved.get(0).getLanguage());
        assertEquals(com.dellivery.conversation.Language.HI, saved.get(1).getLanguage());
        assertEquals(com.dellivery.conversation.Language.EN, saved.get(2).getLanguage());
    }
}
