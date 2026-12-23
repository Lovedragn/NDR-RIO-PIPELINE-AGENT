package com.dellivery.conversation;

import com.dellivery.agent.ConversationOrchestrator;
import com.dellivery.rescue.AddressInput;
import com.dellivery.rescue.RescueActionService;
import com.dellivery.shipment.Shipment;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ops/conversations")
public class ConversationController {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final TimelineService timelineService;
    private final ConversationOrchestrator orchestrator;
    private final RescueActionService rescueActionService;

    public ConversationController(ConversationRepository conversationRepository,
                                  MessageRepository messageRepository,
                                  TimelineService timelineService,
                                  ConversationOrchestrator orchestrator,
                                  RescueActionService rescueActionService) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.timelineService = timelineService;
        this.orchestrator = orchestrator;
        this.rescueActionService = rescueActionService;
    }

    @GetMapping("/{id}")
    public ResponseEntity<ConversationDetailDto> detail(@PathVariable Long id) {
        return conversationRepository.findById(id)
                .map(c -> ResponseEntity.ok(toDetail(c, false, null)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/takeover")
    public ResponseEntity<ConversationDetailDto> takeover(@PathVariable Long id, Authentication auth) {
        return conversationRepository.findById(id).map(c -> {
            String agent = auth != null ? auth.getName() : "ops-agent";
            c.setAiPaused(true);
            c.setAssignedAgentEmail(agent);
            if (c.getStatus() != ConversationStatus.OPTED_OUT && c.getStatus() != ConversationStatus.RESOLVED) {
                c.setStatus(ConversationStatus.ESCALATED);
            }
            c.setLastAction("HUMAN_TAKEOVER");
            conversationRepository.save(c);
            timelineService.record(c.getShipment(), ShipmentEventType.HUMAN_TAKEOVER,
                    "Human takeover activated by " + agent + ". Automated AI replies paused.");
            messageRepository.save(new Message(c, MessageSender.SYSTEM,
                    "Human support agent (" + agent + ") joined the conversation. Automated replies paused.", false, ""));
            return ResponseEntity.ok(toDetail(c, false, null));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/resume-ai")
    public ResponseEntity<ConversationDetailDto> resumeAi(@PathVariable Long id) {
        return conversationRepository.findById(id).map(c -> {
            if (c.getStatus() == ConversationStatus.OPTED_OUT) {
                throw new IllegalStateException("Cannot resume AI on an opted-out conversation.");
            }
            c.setAiPaused(false);
            c.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
            c.setLastAction("AI_RESUMED");
            conversationRepository.save(c);
            return ResponseEntity.ok(toDetail(c, false, null));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/human-reply")
    public ResponseEntity<ConversationDetailDto> humanReply(@PathVariable Long id,
                                                            @Valid @RequestBody TextRequest request,
                                                            Authentication auth) {
        return conversationRepository.findById(id).map(c -> {
            if (c.getStatus() == ConversationStatus.OPTED_OUT) {
                throw new IllegalStateException("Customer is opted out. Outbound messages are blocked.");
            }
            String agent = auth != null ? auth.getName() : "ops-agent";
            c.setAiPaused(true);
            c.setAssignedAgentEmail(agent);
            c.setLastOutboundAt(Instant.now());
            conversationRepository.save(c);
            messageRepository.save(new Message(c, MessageSender.HUMAN_AGENT, request.message(), false, ""));
            timelineService.record(c.getShipment(), ShipmentEventType.HUMAN_REPLY,
                    "Manual reply sent by " + agent + ".");
            return ResponseEntity.ok(toDetail(c, false, null));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/resolve")
    public ResponseEntity<ConversationDetailDto> resolve(@PathVariable Long id,
                                                         @RequestBody(required = false) ResolveRequest req) {
        return conversationRepository.findById(id).map(c -> {
            boolean rescued = req == null || req.rescued();
            String outcome = (req != null && req.outcome() != null && !req.outcome().isBlank())
                    ? req.outcome() : "HUMAN_RESOLVED";
            c.setStatus(ConversationStatus.RESOLVED);
            c.setLastAction(outcome);
            conversationRepository.save(c);
            rescueActionService.recordOutcome(c, outcome, rescued);
            timelineService.record(c.getShipment(), ShipmentEventType.RESOLVED,
                    "Resolved by ops desk (" + outcome + ", rescued=" + rescued + ").");
            return ResponseEntity.ok(toDetail(c, false, null));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/start-outreach")
    public ResponseEntity<ConversationDetailDto> startOutreach(@PathVariable Long id,
                                                               @RequestParam(required = false) String language) {
        return conversationRepository.findById(id).map(c -> {
            Language lang = language != null ? Language.fromCode(language) : c.getLanguage();
            var outcome = orchestrator.sendInitialOutreach(c, lang);
            return ResponseEntity.ok(toDetail(outcome.conversation(), outcome.showAddressCard(), null));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    public ConversationDetailDto toDetail(Conversation c, boolean showAddressCard, Map<String, Object> lastDecision) {
        Shipment s = c.getShipment();
        List<MessageDto> msgs = messageRepository.findByConversationIdOrderByCreatedAtAsc(c.getId()).stream()
                .map(m -> new MessageDto(m.getId(), m.getSender().name(), m.getContent(),
                        m.isPiiMasked(), m.getPiiCategoriesRedacted(), m.getCreatedAt()))
                .toList();
        List<EventDto> events = timelineService.listForShipment(s.getId()).stream()
                .map(e -> new EventDto(e.getId(), e.getEventType().name(), e.getDescription(), e.getCreatedAt()))
                .toList();

        return new ConversationDetailDto(
                c.getId(), c.getConversationCode(), c.getStatus().name(), c.getLanguage().getCode(),
                c.getCurrentIntent(), c.getLastSentiment(), c.getLastIntentConfidence(),
                c.getLastEscalationScore(), c.getLastDecisionSource(), c.getLastAction(),
                c.getPendingActionType(), c.getPendingDate(), c.getPendingSlot(),
                c.isAiPaused(), c.getAssignedAgentEmail(), c.getRemindersSent(),
                c.getContextSummary(), c.toStructuredSummaryMap(), showAddressCard, lastDecision,
                new ShipmentSummaryDto(s.getId(), s.getAwb(), s.getNdrId(), s.getBrand(),
                        s.getCustomerDisplayName(), s.getCustomerPhoneMasked(),
                        s.getCustomerCity(), s.getCustomerPincode(), s.getReasonCode().name(),
                        s.getPaymentMode().name(), s.getCodAmount().toPlainString(),
                        s.getShipmentStatus().name(), s.getScheduledDate(), s.getScheduledSlot(),
                        s.getLocalAddressSummary()),
                msgs, events
        );
    }

    public record TextRequest(@NotBlank String message) {}
    public record ResolveRequest(String outcome, boolean rescued) {}
    public record MessageDto(Long id, String sender, String content, boolean piiMasked,
                             String piiCategoriesRedacted, Instant createdAt) {}
    public record EventDto(Long id, String eventType, String description, Instant createdAt) {}
    public record ShipmentSummaryDto(
            Long id, String awb, String ndrId, String brand, String customerName,
            String customerPhoneMasked, String city, String pincode, String reasonCode,
            String paymentMode, String codAmount, String shipmentStatus,
            LocalDate scheduledDate, String scheduledSlot, String localAddressSummary
    ) {}
    public record ConversationDetailDto(
            Long id, String conversationCode, String status, String language,
            String currentIntent, String lastSentiment, Double lastIntentConfidence,
            Double lastEscalationScore, String lastDecisionSource, String lastAction,
            String pendingActionType, LocalDate pendingDate, String pendingSlot,
            boolean aiPaused, String assignedAgentEmail, int remindersSent,
            String contextSummary, Map<String, Object> structuredSummary, boolean showAddressCard, Map<String, Object> lastDecision,
            ShipmentSummaryDto shipment, List<MessageDto> messages, List<EventDto> timeline
    ) {}
}
