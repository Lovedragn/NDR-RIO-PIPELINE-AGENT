package com.dellivery.conversation;

import com.dellivery.agent.ConversationOrchestrator;
import com.dellivery.agent.RoutingMetricsService;
import com.dellivery.rescue.AddressInput;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Public WhatsApp-style customer chat simulator API (single test channel per ADR/Q3).
 * Supports interactive button payloads, hybrid routing inspection, and live telemetry.
 * Raw messages are scrubbed locally before any AI call.
 */
@RestController
@RequestMapping("/api/simulator")
public class SimulatorController {

    private final ConversationRepository conversationRepository;
    private final ConversationController conversationController;
    private final ConversationOrchestrator orchestrator;
    private final RoutingMetricsService routingMetrics;

    public SimulatorController(ConversationRepository conversationRepository,
                               ConversationController conversationController,
                               ConversationOrchestrator orchestrator,
                               RoutingMetricsService routingMetrics) {
        this.conversationRepository = conversationRepository;
        this.conversationController = conversationController;
        this.orchestrator = orchestrator;
        this.routingMetrics = routingMetrics;
    }

    @GetMapping("/conversations")
    public List<Map<String, Object>> listThreads() {
        return conversationRepository.findAll().stream()
                .sorted((a, b) -> b.getUpdatedAt().compareTo(a.getUpdatedAt()))
                .map(c -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", c.getId());
                    m.put("conversationCode", c.getConversationCode());
                    m.put("awb", c.getShipment().getAwb());
                    m.put("brand", c.getShipment().getBrand());
                    m.put("customerName", c.getShipment().getCustomerDisplayName());
                    m.put("reasonCode", c.getShipment().getReasonCode().name());
                    m.put("status", c.getStatus().name());
                    m.put("language", c.getLanguage().getCode());
                    m.put("aiPaused", c.isAiPaused());
                    return m;
                })
                .toList();
    }

    @GetMapping("/metrics")
    public Map<String, Object> getRoutingMetrics() {
        return routingMetrics.snapshot();
    }

    @GetMapping("/conversations/{id}")
    public ResponseEntity<ConversationController.ConversationDetailDto> getThread(@PathVariable Long id) {
        return conversationRepository.findById(id)
                .map(c -> {
                    boolean showCard = c.getStatus() == ConversationStatus.COLLECTING_DETAILS
                            && "ADDRESS_UPDATE".equals(c.getPendingActionType());
                    Map<String, Object> lastRouting = buildPersistedRouting(c);
                    if (lastRouting != null) {
                        lastRouting.put("interactiveButtons", orchestrator.buildInteractiveButtons(c));
                    }
                    return ResponseEntity.ok(conversationController.toDetail(c, showCard, lastRouting));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/conversations/{id}/start")
    public ResponseEntity<ConversationController.ConversationDetailDto> start(
            @PathVariable Long id,
            @RequestParam(required = false) String language
    ) {
        return conversationRepository.findById(id).map(c -> {
            Language override = (language != null && !language.isBlank())
                    ? Language.fromCode(language)
                    : null;
            var out = orchestrator.sendInitialOutreach(c, override);
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("processingMethod", "JAVA_RULE");
            meta.put("source", "JAVA_RULE");
            meta.put("intent", "REASON_OPENER_" + out.conversation().getShipment().getReasonCode().name());
            meta.put("sentiment", "CALM");
            meta.put("emotionSignals", List.of());
            meta.put("urgency", "LOW");
            meta.put("intentConfidence", 1.0);
            meta.put("escalationScore", 0.0);
            meta.put("requiresHumanHandover", false);
            meta.put("routingReason", "Deterministic reason opener for " + out.conversation().getShipment().getReasonCode().name());
            meta.put("selectedAction", out.conversation().getLastAction());
            meta.put("interactiveButtons", out.interactiveButtons());
            return ResponseEntity.ok(conversationController.toDetail(out.conversation(), out.showAddressCard(), meta));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/conversations/{id}/message")
    public ResponseEntity<ConversationController.ConversationDetailDto> sendCustomerMessage(
            @PathVariable Long id,
            @Valid @RequestBody SimulatorMessageRequest request
    ) {
        return conversationRepository.findById(id).map(c -> {
            Language lang = request.language() != null && !request.language().isBlank()
                    ? Language.fromCode(request.language()) : null;
            var out = orchestrator.handleCustomerMessage(c, request.message(), lang, request.buttonPayload());
            Map<String, Object> decisionMap = buildDecisionMap(out);
            return ResponseEntity.ok(conversationController.toDetail(out.conversation(), out.showAddressCard(), decisionMap));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/conversations/{id}/address")
    public ResponseEntity<ConversationController.ConversationDetailDto> submitStructuredAddress(
            @PathVariable Long id,
            @Valid @RequestBody AddressInput input
    ) {
        return conversationRepository.findById(id).map(c -> {
            var out = orchestrator.handleStructuredAddress(c, input);
            return ResponseEntity.ok(conversationController.toDetail(out.conversation(), false, buildDecisionMap(out)));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    private Map<String, Object> buildDecisionMap(ConversationOrchestrator.OrchestrationOutcome out) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (out.decision() != null) {
            var d = out.decision();
            map.put("processingMethod", d.processingMethod().name());
            map.put("intent", d.intent());
            map.put("intentConfidence", d.intentConfidence());
            map.put("intentProbabilities", d.intentProbabilities());
            map.put("sentiment", d.sentiment());
            map.put("sentimentProbabilities", d.sentimentProbabilities());
            map.put("emotionSignals", d.emotionSignals());
            map.put("urgency", d.urgency());
            map.put("ambiguous", d.ambiguous());
            map.put("needsGenerativeAi", d.needsGenerativeAi());
            map.put("routingReason", d.routingReason());
            map.put("customerAgreed", d.customerAgreed());
            map.put("requiresHumanHandover", d.requiresHumanHandover());
            map.put("escalationScore", d.escalationScore());
            map.put("source", d.source());
        } else {
            map.put("processingMethod", out.conversation().getLastProcessingMethod());
            map.put("source", out.conversation().getLastDecisionSource());
            map.put("intent", out.conversation().getCurrentIntent());
            map.put("sentiment", out.conversation().getLastSentiment());
            map.put("escalationScore", out.conversation().getLastEscalationScore() != null ? out.conversation().getLastEscalationScore() : 0.0);
        }
        map.put("selectedAction", out.conversation().getLastAction());
        map.put("interactiveButtons", out.interactiveButtons());
        return map;
    }

    private Map<String, Object> buildPersistedRouting(Conversation c) {
        if (c.getLastProcessingMethod() == null && c.getCurrentIntent() == null) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("processingMethod", c.getLastProcessingMethod() != null ? c.getLastProcessingMethod() : "DECISION_MODEL");
        map.put("source", c.getLastDecisionSource() != null ? c.getLastDecisionSource() : "FALLBACK_RULES");
        map.put("intent", c.getCurrentIntent());
        map.put("intentConfidence", c.getLastIntentConfidence() != null ? c.getLastIntentConfidence() : 0.0);
        map.put("sentiment", c.getLastSentiment());
        map.put("emotionSignals", c.getLastEmotionSignals() != null && !c.getLastEmotionSignals().isBlank()
                ? List.of(c.getLastEmotionSignals().split(",")) : List.of());
        map.put("urgency", c.getLastUrgency() != null ? c.getLastUrgency() : "LOW");
        map.put("routingReason", c.getLastRoutingReason());
        map.put("selectedAction", c.getLastAction());
        map.put("escalationScore", c.getLastEscalationScore() != null ? c.getLastEscalationScore() : 0.0);
        map.put("requiresHumanHandover", c.getStatus() == ConversationStatus.ESCALATED || c.isAiPaused());
        return map;
    }

    public record SimulatorMessageRequest(@NotBlank String message, String language, String buttonPayload) {}
}
