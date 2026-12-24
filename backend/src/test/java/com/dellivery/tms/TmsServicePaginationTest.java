package com.dellivery.tms;

import com.dellivery.conversation.ConversationRepository;
import com.dellivery.safety.PiiProtectionService;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsDtos.TmsAddress;
import com.dellivery.tms.TmsDtos.TmsCustomer;
import com.dellivery.tms.TmsDtos.TmsNdrPage;
import com.dellivery.tms.TmsDtos.TmsNdrSummary;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TmsServicePaginationTest {

    @Test
    void pollsAcrossMultiplePagesFollowingNextPageAndDeduplicates() {
        TmsClient client = mock(TmsClient.class);
        IdempotencyService idempotency = mock(IdempotencyService.class);
        ShipmentRepository shipmentRepo = mock(ShipmentRepository.class);
        ConversationRepository convRepo = mock(ConversationRepository.class);
        TimelineService timeline = mock(TimelineService.class);
        PiiProtectionService pii = new PiiProtectionService();

        TmsService service = new TmsService(client, idempotency, shipmentRepo, convRepo, timeline, pii);

        when(client.isLive()).thenReturn(true);
        TmsNdrSummary s1 = new TmsNdrSummary("NDR-P1", "AWB-P1", "boAt", "COD_NOT_READY",
                "No cash", 1, Instant.now(), "COD", BigDecimal.valueOf(500),
                new TmsCustomer("A", "9999900001", "en"), new TmsAddress("L1", "Mumbai", "400001"));
        TmsNdrSummary s2 = new TmsNdrSummary("NDR-P2", "AWB-P2", "Plum", "FUTURE_DELIVERY_REQUESTED",
                "Later", 1, Instant.now(), "COD", BigDecimal.valueOf(700),
                new TmsCustomer("B", "9999900002", "hi"), new TmsAddress("L2", "Delhi", "110001"));
        TmsNdrSummary dup = new TmsNdrSummary("NDR-P1", "AWB-P1", "boAt", "COD_NOT_READY",
                "No cash", 1, Instant.now(), "COD", BigDecimal.valueOf(500),
                new TmsCustomer("A", "9999900001", "en"), new TmsAddress("L1", "Mumbai", "400001"));

        when(client.fetchNdrEvents(1, 50)).thenReturn(new TmsNdrPage(List.of(s1), 2));
        when(client.fetchNdrEvents(2, 50)).thenReturn(new TmsNdrPage(List.of(s2, dup), null));
        when(shipmentRepo.findByAwb("AWB-P1")).thenReturn(Optional.empty(), Optional.of(mock()));
        when(shipmentRepo.findByAwb("AWB-P2")).thenReturn(Optional.empty());
        when(shipmentRepo.existsByNdrId(any())).thenReturn(false);
        when(shipmentRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        int ingested = service.pollNdrFeed(100);
        assertEquals(2, ingested);
        verify(client).fetchNdrEvents(1, 50);
        verify(client).fetchNdrEvents(2, 50);
        verify(client, never()).fetchNdrEvents(eq(3), anyInt());

        var convCaptor = org.mockito.ArgumentCaptor.forClass(com.dellivery.conversation.Conversation.class);
        verify(convRepo, times(2)).save(convCaptor.capture());
        assertEquals(com.dellivery.conversation.Language.EN, convCaptor.getAllValues().get(0).getLanguage());
        assertEquals(com.dellivery.conversation.Language.HI, convCaptor.getAllValues().get(1).getLanguage());
    }
}
