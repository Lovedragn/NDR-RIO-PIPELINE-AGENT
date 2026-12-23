package com.dellivery.conversation;

import com.dellivery.agent.ConversationOrchestrator;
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
 * Raw messages are scrubbed locally before any AI call.
 */
@RestController
@RequestMapping("/api/simulator")
public class SimulatorController {

    private final ConversationRepository conversationRepository;
    private final ConversationController conversationController;
    private final ConversationOrchestrator orchestrator;

    public SimulatorController(ConversationRepository conversationRepository,
                               ConversationController conversationController,
                               ConversationOrchestrator orchestrator) {
        this.conversationRepository = conversationRepository;
        this.conversationController = conversationController;
        this.orchestrator = orchestrator;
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

    @GetMapping("/conversations/{id}")
    public ResponseEntity<ConversationController.ConversationDetailDto> getThread(@PathVariable Long id) {
        return conversationRepository.findById(id)
                .map(c -> {
                    boolean showCard = c.getStatus() == ConversationStatus.COLLECTING_DETAILS
                            && "ADDRESS_UPDATE".equals(c.getPendingActionType());
                    return ResponseEntity.ok(conversationController.toDetail(c, showCard, null));
                })
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/conversations/{id}/start")
    public ResponseEntity<ConversationController.ConversationDetailDto> start(
            @PathVariable Long id,
            @RequestParam(defaultValue = "en") String language
    ) {
        return conversationRepository.findById(id).map(c -> {
            var out = orchestrator.sendInitialOutreach(c, Language.fromCode(language));
            return ResponseEntity.ok(conversationController.toDetail(out.conversation(), out.showAddressCard(), null));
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
            var out = orchestrator.handleCustomerMessage(c, request.message(), lang);
            Map<String, Object> decisionMap = null;
            if (out.decision() != null) {
                decisionMap = new LinkedHashMap<>();
                decisionMap.put("intent", out.decision().intent());
                decisionMap.put("intentConfidence", out.decision().intentConfidence());
                decisionMap.put("intentProbabilities", out.decision().intentProbabilities());
                decisionMap.put("sentiment", out.decision().sentiment());
                decisionMap.put("sentimentProbabilities", out.decision().sentimentProbabilities());
                decisionMap.put("customerAgreed", out.decision().customerAgreed());
                decisionMap.put("requiresHumanHandover", out.decision().requiresHumanHandover());
                decisionMap.put("escalationScore", out.decision().escalationScore());
                decisionMap.put("source", out.decision().source());
            }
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
            return ResponseEntity.ok(conversationController.toDetail(out.conversation(), false, null));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

    public record SimulatorMessageRequest(@NotBlank String message, String language) {}
}
