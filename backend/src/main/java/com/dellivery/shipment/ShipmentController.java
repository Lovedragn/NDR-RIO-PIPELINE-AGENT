package com.dellivery.shipment;

import com.dellivery.conversation.Conversation;
import com.dellivery.conversation.ConversationRepository;
import com.dellivery.conversation.ConversationStatus;
import com.dellivery.conversation.Language;
import com.dellivery.timeline.ShipmentEvent;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ops/shipments")
public class ShipmentController {

    private final ShipmentRepository shipmentRepository;
    private final ConversationRepository conversationRepository;
    private final BrandConfigRepository brandConfigRepository;
    private final TimelineService timelineService;
    private final TmsService tmsService;

    public ShipmentController(ShipmentRepository shipmentRepository,
                              ConversationRepository conversationRepository,
                              BrandConfigRepository brandConfigRepository,
                              TimelineService timelineService,
                              TmsService tmsService) {
        this.shipmentRepository = shipmentRepository;
        this.conversationRepository = conversationRepository;
        this.brandConfigRepository = brandConfigRepository;
        this.timelineService = timelineService;
        this.tmsService = tmsService;
    }

    @GetMapping
    public List<ShipmentListItem> list(
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) NdrReason reason,
            @RequestParam(required = false) ShipmentStatus shipmentStatus,
            @RequestParam(required = false) ConversationStatus conversationStatus,
            @RequestParam(required = false) Language language,
            @RequestParam(required = false) String search
    ) {
        return conversationRepository.findAll().stream()
                .filter(c -> brand == null || brand.isBlank() || c.getShipment().getBrand().equalsIgnoreCase(brand))
                .filter(c -> reason == null || c.getShipment().getReasonCode() == reason)
                .filter(c -> shipmentStatus == null || c.getShipment().getShipmentStatus() == shipmentStatus)
                .filter(c -> conversationStatus == null || c.getStatus() == conversationStatus)
                .filter(c -> language == null || c.getLanguage() == language)
                .filter(c -> {
                    if (search == null || search.isBlank()) return true;
                    String q = search.toLowerCase();
                    return c.getShipment().getAwb().toLowerCase().contains(q)
                            || c.getShipment().getBrand().toLowerCase().contains(q)
                            || c.getShipment().getCustomerDisplayName().toLowerCase().contains(q)
                            || c.getConversationCode().toLowerCase().contains(q);
                })
                .sorted((a, b) -> b.getUpdatedAt().compareTo(a.getUpdatedAt()))
                .map(this::toItem)
                .toList();
    }

    @GetMapping("/{awb}/timeline")
    public ResponseEntity<List<ShipmentEventDto>> timeline(@PathVariable String awb) {
        return shipmentRepository.findByAwb(awb)
                .map(s -> ResponseEntity.ok(timelineService.listForShipment(s.getId()).stream()
                        .map(e -> new ShipmentEventDto(e.getId(), e.getEventType().name(), e.getDescription(), e.getCreatedAt()))
                        .toList()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/sync-tms")
    public Map<String, Object> syncFromTms(@RequestParam(defaultValue = "25") int limit) {
        int ingested = tmsService.pollNdrFeed(limit);
        return Map.of("live", tmsService.isLive(), "ingested", ingested);
    }

    @GetMapping("/brands")
    public List<BrandConfig> brands() {
        return brandConfigRepository.findAll();
    }

    private ShipmentListItem toItem(Conversation c) {
        Shipment s = c.getShipment();
        return new ShipmentListItem(
                s.getId(), s.getAwb(), s.getNdrId(), s.getBrand(),
                s.getCustomerDisplayName(), s.getCustomerPhoneMasked(),
                s.getCustomerCity(), s.getCustomerPincode(),
                s.getReasonCode().name(), s.getPaymentMode().name(),
                s.getCodAmount(), s.getShipmentStatus().name(),
                s.getScheduledDate(), s.getScheduledSlot(), s.getAttemptedAt(),
                c.getId(), c.getConversationCode(), c.getStatus().name(),
                c.getLanguage().getCode(), c.getCurrentIntent(), c.getLastSentiment(),
                c.getLastEscalationScore(), c.isAiPaused(), c.getUpdatedAt()
        );
    }

    public record ShipmentListItem(
            Long shipmentId, String awb, String ndrId, String brand,
            String customerName, String customerPhoneMasked, String city, String pincode,
            String reasonCode, String paymentMode, BigDecimal codAmount, String shipmentStatus,
            LocalDate scheduledDate, String scheduledSlot, Instant attemptedAt,
            Long conversationId, String conversationCode, String conversationStatus,
            String language, String currentIntent, String lastSentiment,
            Double lastEscalationScore, boolean aiPaused, Instant updatedAt
    ) {}

    public record ShipmentEventDto(Long id, String eventType, String description, Instant createdAt) {}
}
