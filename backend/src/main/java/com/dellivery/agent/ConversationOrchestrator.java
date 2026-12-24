package com.dellivery.agent;

import com.dellivery.conversation.*;
import com.dellivery.rescue.AddressInput;
import com.dellivery.rescue.DeliveryDateValidator;
import com.dellivery.rescue.RescueActionService;
import com.dellivery.safety.EscalationService;
import com.dellivery.safety.PiiProtectionService;
import com.dellivery.safety.PiiScrubResult;
import com.dellivery.safety.StopDetectionService;
import com.dellivery.shipment.NdrReason;
import com.dellivery.shipment.Shipment;
import com.dellivery.shipment.ShipmentRepository;
import com.dellivery.shipment.ShipmentStatus;
import com.dellivery.timeline.ShipmentEventType;
import com.dellivery.timeline.TimelineService;
import com.dellivery.tms.TmsService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Hybrid 3-level Conversation Orchestrator:
 *   Level 1: JAVA_RULE        — STOP, validated interactive button payloads, unambiguous greetings/thanks, safe ambiguous "OK" guard.
 *   Level 2: DECISION_MODEL   — Gemini Decision 2 (with fallback) receiving sanitized message + previous assistant context.
 *   Level 3: GENERATIVE_MODEL — Gemini Generative AI (`gemini-3.5-flash-lite`) for empathetic complaints, urgency, multi-request, conflicts, or low confidence.
 *
 * AI models never execute TMS operations directly; Java validates state, consent, dates (IST), pincodes, and idempotency.
 */
@Service
public class ConversationOrchestrator {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Pattern EXACT_GREETING = Pattern.compile(
            "(?i)^\\s*(hi|hello|hey|namaste|vanakkam|नमस्ते|வணக்கம்)[!.,\\s]*$"
    );
    private static final Pattern EXACT_THANKS = Pattern.compile(
            "(?i)^\\s*(thanks|thank\\s+you|thx|ty|dhanyavaad|shukriya|धन्यवाद|நன்றி)[!.,\\s]*$"
    );
    private static final Pattern EXACT_GOODBYE = Pattern.compile(
            "(?i)^\\s*((ok|okay|k|thanks|thank\\s+you|alright|fine|accha|theek)[,\\s]+)?(bye|byw|goodbye|good\\s+bye|see\\s+you|see\\s+ya|take\\s+care|tc|alvida|tata|अलविदा|பை)(\\s+(thanks|thank\\s+you|for\\s+now))?[!.,\\s]*$"
    );
    private static final Pattern BARE_AMBIGUOUS_ACK = Pattern.compile(
            "(?i)^\\s*(ok|okay|k|hmm|alright|fine|accha|theek)[!.,\\s]*$"
    );

    private final ConversationRepository conversationRepository;
    private final CustomerProfileRepository customerProfileRepository;
    private final CustomerProfileKeyService customerProfileKeyService;
    private final MessageRepository messageRepository;
    private final ShipmentRepository shipmentRepository;
    private final TmsService tmsService;
    private final StopDetectionService stopDetectionService;
    private final PiiProtectionService piiProtectionService;
    private final EscalationService escalationService;
    private final DecisionClassifier decisionClassifier;
    private final GeminiConversationService geminiConversationService;
    private final ContextSummaryService contextSummaryService;
    private final DeliveryDateValidator dateValidator;
    private final RescueActionService rescueActionService;
    private final TimelineService timelineService;
    private final RoutingMetricsService routingMetrics;

    public ConversationOrchestrator(ConversationRepository conversationRepository,
                                    CustomerProfileRepository customerProfileRepository,
                                    CustomerProfileKeyService customerProfileKeyService,
                                    MessageRepository messageRepository,
                                    ShipmentRepository shipmentRepository,
                                    TmsService tmsService,
                                    StopDetectionService stopDetectionService,
                                    PiiProtectionService piiProtectionService,
                                    EscalationService escalationService,
                                    DecisionClassifier decisionClassifier,
                                    GeminiConversationService geminiConversationService,
                                    ContextSummaryService contextSummaryService,
                                    DeliveryDateValidator dateValidator,
                                    RescueActionService rescueActionService,
                                    TimelineService timelineService,
                                    RoutingMetricsService routingMetrics) {
        this.conversationRepository = conversationRepository;
        this.customerProfileRepository = customerProfileRepository;
        this.customerProfileKeyService = customerProfileKeyService;
        this.messageRepository = messageRepository;
        this.shipmentRepository = shipmentRepository;
        this.tmsService = tmsService;
        this.stopDetectionService = stopDetectionService;
        this.piiProtectionService = piiProtectionService;
        this.escalationService = escalationService;
        this.decisionClassifier = decisionClassifier;
        this.geminiConversationService = geminiConversationService;
        this.contextSummaryService = contextSummaryService;
        this.dateValidator = dateValidator;
        this.rescueActionService = rescueActionService;
        this.timelineService = timelineService;
        this.routingMetrics = routingMetrics;
    }

    @Transactional
    public OrchestrationOutcome sendInitialOutreach(Conversation conversation, Language preferredLanguage) {
        if (conversation.getStatus() == ConversationStatus.OPTED_OUT) {
            return new OrchestrationOutcome(conversation, null, false, null, List.of());
        }
        if (preferredLanguage != null) {
            conversation.setLanguage(preferredLanguage);
        }
        Shipment shipment = tmsService.ensureEnriched(conversation.getShipment());
        LocalDate offeredDate = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
        String offeredSlot = "evening";
        NdrReason reason = shipment.getReasonCode();

        String reply = geminiConversationService.reasonStarterReply(
                conversation.getLanguage(), reason, shipment.getAwb(), offeredDate, offeredSlot);

        boolean showAddressCard = false;
        switch (reason) {
            case ADDRESS_ISSUE -> {
                showAddressCard = true;
                conversation.setPendingActionType("ADDRESS_UPDATE");
                conversation.setPendingDate(null);
                conversation.setPendingSlot(null);
                conversation.setStatus(ConversationStatus.COLLECTING_DETAILS);
                conversation.setLastAction("REQUESTED_ADDRESS_CARD");
            }
            case CUSTOMER_REFUSED -> {
                conversation.setPendingActionType(null);
                conversation.setPendingDate(null);
                conversation.setPendingSlot(null);
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("REASON_OPENER_SENT");
            }
            default -> {
                conversation.setPendingActionType("RESCHEDULE");
                conversation.setPendingDate(offeredDate);
                conversation.setPendingSlot(offeredSlot);
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("REASON_OPENER_SENT");
            }
        }
        conversation.setLastProcessingMethod(RoutingMethod.JAVA_RULE.name());
        conversation.setLastRoutingReason("Deterministic reason opener for " + reason.name());
        conversation.setLastOutboundAt(Instant.now());
        conversationRepository.save(conversation);

        Message msg = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
        timelineService.record(shipment, ShipmentEventType.OUTBOUND_INITIAL,
                "Initial NDR opener sent for " + reason + " in " + conversation.getLanguage().getLabel()
                        + (showAddressCard ? " (Address Card requested)." : " (next slot " + offeredDate + " " + offeredSlot + ")."));
        return new OrchestrationOutcome(conversation, msg, showAddressCard, null, buildInteractiveButtons(conversation));
    }

    @Transactional
    public OrchestrationOutcome handleCustomerMessage(Conversation conversation, String rawText, Language explicitLanguage) {
        return handleCustomerMessage(conversation, rawText, explicitLanguage, null);
    }

    @Transactional
    public OrchestrationOutcome handleCustomerMessage(Conversation conversation, String rawText,
                                                      Language explicitLanguage, String buttonPayload) {
        long startNs = System.nanoTime();
        Shipment shipment = tmsService.ensureEnriched(conversation.getShipment());

        // Block further processing if already opted out
        if (conversation.getStatus() == ConversationStatus.OPTED_OUT) {
            Message blocked = messageRepository.save(new Message(
                    conversation, MessageSender.SYSTEM,
                    "Customer is opted out. No outbound messages permitted.", false, ""));
            return new OrchestrationOutcome(conversation, blocked, false, null, List.of());
        }

        if (explicitLanguage != null) {
            conversation.setLanguage(explicitLanguage);
        }

        // Capture prior sanitized context BEFORE saving current message
        List<Message> priorMessages = messageRepository.findByConversationIdOrderByCreatedAtAsc(conversation.getId());
        Instant now = Instant.now();
        contextSummaryService.summarizeIfNeeded(conversation, priorMessages, now);
        String lastAssistantMessage = findLastAssistantMessage(priorMessages);
        String recentHistory = contextSummaryService.formatSlidingWindow(priorMessages);
        CustomerProfile profile = getOrCreateProfile(shipment, conversation.getLanguage());
        String profileNote = profile.toPromptNote();

        // 1. Mandatory local PII scrub BEFORE persisting or calling any AI model (ADR-0001)
        PiiScrubResult scrub = piiProtectionService.scrub(rawText);
        String storedContent = scrub.sanitizedText();
        MessageType inboundType = (buttonPayload != null && !buttonPayload.isBlank())
                ? MessageType.INTERACTIVE_BUTTON
                : MessageType.TEXT;
        messageRepository.save(new Message(
                conversation, MessageSender.CUSTOMER, storedContent, scrub.redacted(), scrub.categoriesCsv(),
                inboundType, buttonPayload != null && !buttonPayload.isBlank() ? buttonPayload.trim() : null,
                null, null, null));
        conversation.setLastCustomerReplyAt(Instant.now());
        timelineService.record(shipment, conversation, ShipmentEventType.CUSTOMER_REPLY,
                "Customer message received.", "RECORDED", "CUSTOMER", null);
        if (scrub.redacted()) {
            timelineService.record(shipment, ShipmentEventType.PII_SCRUBBED,
                    "Local PII scrub redacted [" + scrub.categoriesCsv() + "] before AI call.");
        }

        // 2. LEVEL 1 — Deterministic STOP / Opt-Out short-circuit (ZERO AI calls)
        if (stopDetectionService.isOptOut(rawText)) {
            rescueActionService.enforceOptOut(conversation);
            profile.setOptedOut(true);
            customerProfileRepository.save(profile);
            DecisionResult stopDecision = DecisionResult.javaRule(
                    "OPT_OUT", "CALM", false, false, 0.0,
                    conversation.getLanguage(), "Exact STOP/opt-out handled deterministically without AI");
            applyDecisionMetadata(conversation, stopDecision);
            String ack = geminiConversationService.templateReply(
                    conversation.getLanguage(), "OPT_OUT_ACK", shipment.getAwb(), null, null);
            Message out = messageRepository.save(new Message(
                    conversation, MessageSender.SYSTEM, ack, false, "",
                    MessageType.SYSTEM_EVENT, null, stopDecision.intent(), stopDecision.sentiment(),
                    stopDecision.processingMethod().name()));
            conversationRepository.save(conversation);
            routingMetrics.recordJavaRule(elapsedMs(startNs));
            return new OrchestrationOutcome(conversation, out, false, stopDecision, List.of());
        }

        // 3. Respect human takeover pause
        if (conversation.isAiPaused()) {
            conversationRepository.save(conversation);
            routingMetrics.recordJavaRule(elapsedMs(startNs));
            return new OrchestrationOutcome(conversation, null, false, null, List.of());
        }

        // 4. LEVEL 1 — Validated WhatsApp interactive button payload (ZERO AI calls)
        if (buttonPayload != null && !buttonPayload.isBlank()) {
            OrchestrationOutcome btnOut = handleButtonPayload(conversation, shipment, buttonPayload.trim(), startNs);
            if (btnOut != null) {
                return btnOut;
            }
        }

        // 5. LEVEL 1 — Exact greetings & thanks (ZERO AI calls)
        String trimmed = rawText == null ? "" : rawText.trim();
        if (EXACT_GREETING.matcher(trimmed).matches()) {
            DecisionResult d = DecisionResult.javaRule(
                    "GREETING", "CALM", false, false, 0.0,
                    conversation.getLanguage(), "Simple greeting handled by Java rule without AI");
            return finishJavaRuleReply(conversation, shipment, d, "GREETING_ACK",
                    dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1)), "evening", startNs);
        }
        if (EXACT_THANKS.matcher(trimmed).matches()) {
            DecisionResult d = DecisionResult.javaRule(
                    "THANKS", "CALM", false, false, 0.0,
                    conversation.getLanguage(), "Simple acknowledgement handled by Java rule without AI");
            return finishJavaRuleReply(conversation, shipment, d, "THANKS_ACK",
                    shipment.getScheduledDate(), shipment.getScheduledSlot(), startNs);
        }
        if (EXACT_GOODBYE.matcher(trimmed).matches()) {
            DecisionResult d = DecisionResult.javaRule(
                    "GOODBYE", "CALM", false, false, 0.0,
                    conversation.getLanguage(), "Simple farewell handled by Java rule without mutating shipment");
            return finishJavaRuleReply(conversation, shipment, d, "GOODBYE_ACK",
                    shipment.getScheduledDate(), shipment.getScheduledSlot(), startNs);
        }

        // 6. LEVEL 1 — Safety guard: bare "OK" after greeting/no explicit confirmation question MUST clarify, never execute!
        if (BARE_AMBIGUOUS_ACK.matcher(trimmed).matches()
                && conversation.getStatus() != ConversationStatus.WAITING_FOR_CONFIRMATION) {
            DecisionResult d = DecisionResult.javaRule(
                    "CLARIFY_AMBIGUOUS", "CALM", false, false, 0.05,
                    conversation.getLanguage(), "Bare 'OK' without explicit confirmation question; asking clarification instead of mutating shipment");
            conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
            conversation.setLastAction("CLARIFICATION_SENT");
            return finishJavaRuleReply(conversation, shipment, d, "CLARIFY_AMBIGUOUS",
                    dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1)), "evening", startNs);
        }

        // 7. LEVEL 2 — System One: Decision Classifier (receives ONLY sanitized text + prior assistant question!)
        DecisionResult decision = decisionClassifier.classify(
                scrub.sanitizedText(),
                conversation.getLanguage(),
                shipment.getReasonCode(),
                conversation.getPendingActionType(),
                lastAssistantMessage
        );
        conversation.setLanguage(decision.detectedLanguage());
        profile.setPreferredLanguage(decision.detectedLanguage());
        customerProfileRepository.save(profile);
        applyDecisionMetadata(conversation, decision);

        timelineService.record(shipment, ShipmentEventType.AI_DECISION,
                "Hybrid [" + decision.processingMethod() + "] (" + decision.source() + "): intent=" + decision.intent()
                        + " (" + Math.round(decision.intentConfidence() * 100) + "%), sentiment="
                        + decision.sentiment() + ", urgency=" + decision.urgency()
                        + ", escalation=" + decision.escalationScore());

        String shipmentCtx = "Brand=" + shipment.getBrand()
                + ", Payment=" + shipment.getPaymentMode()
                + ", COD=" + shipment.getCodAmount()
                + ", City=" + shipment.getCustomerCity();

        // 8. Escalation / Abusive guard
        if (escalationService.shouldEscalate(decision)) {
            boolean abusive = escalationService.isAbusive(decision);
            String actionHint = abusive ? "CLOSE_ABUSIVE" : "ESCALATE_APOLOGY";
            String reply = geminiConversationService.generateReply(
                    conversation.getLanguage(), actionHint, scrub.sanitizedText(),
                    shipment.getAwb(), shipment.getReasonCode(), null, null,
                    recentHistory, conversation.getContextSummary(), profileNote,
                    conversation.getStatus().name(), shipmentCtx, decision);

            conversation.setStatus(ConversationStatus.ESCALATED);
            conversation.setAiPaused(true);
            conversation.setLastAction(abusive ? "ABUSIVE_CLOSED_ESCALATED" : "ESCALATED_TO_HUMAN");
            profile.incrementEscalations();
            customerProfileRepository.save(profile);
            contextSummaryService.summarizeIfNeeded(conversation,
                    messageRepository.findByConversationIdOrderByCreatedAtAsc(conversation.getId()), Instant.now());
            shipment.setShipmentStatus(ShipmentStatus.ESCALATED);
            shipmentRepository.save(shipment);
            conversationRepository.save(conversation);

            timelineService.record(shipment, ShipmentEventType.ESCALATED_HUMAN,
                    "Escalated to human desk (sentiment=" + decision.sentiment() + ", score=" + decision.escalationScore() + ").");
            Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
            recordHybridLatency(decision, startNs);
            return new OrchestrationOutcome(conversation, out, false, decision, List.of());
        }

        // 9. Route intent through Java business rules + Level 3 generative AI when warranted
        String rawLower = rawText == null ? "" : rawText.toLowerCase(Locale.ROOT);
        boolean requestAddressCard = false;
        String reply;

        switch (decision.intent()) {
            case "OPEN_CONVERSATION" -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                boolean isDecline = decision.routingReason() != null && decision.routingReason().startsWith("Customer declined pending action");
                if (isDecline) {
                    conversation.setPendingActionType(null);
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                    conversation.setLastAction("PENDING_ACTION_DECLINED");
                } else if (conversation.getStatus() != ConversationStatus.RESOLVED) {
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                    conversation.setLastAction("OPEN_CONVERSATION_REPLIED");
                }
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "OPEN_CONVERSATION", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening",
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "EMOTIONAL_COMPLAINT" -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                conversation.setPendingActionType("RESCHEDULE");
                conversation.setPendingDate(next);
                conversation.setPendingSlot("evening");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("EMPATHETIC_RESCHEDULE_OFFERED");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "EMPATHETIC_COMPLAINT", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening",
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "CLARIFY_CONFLICT" -> {
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("CLARIFICATION_SENT");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "CLARIFY_CONFLICT", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), null, null,
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "CONFIRM_PENDING" -> reply = executePendingAction(conversation, shipment, scrub.sanitizedText(),
                    recentHistory, profileNote, shipmentCtx, decision);
            case "RESCHEDULE" -> {
                LocalDate requestedDate = dateValidator.parseRequestedDate(rawLower);
                String parsedSlot = dateValidator.parseRequestedSlot(rawLower);
                String requestedSlot = parsedSlot != null ? parsedSlot
                        : (conversation.getPendingSlot() != null ? conversation.getPendingSlot() : "evening");
                DeliveryDateValidator.ValidationResult val = dateValidator.validate(requestedDate, requestedSlot);

                if (!val.valid()) {
                    conversation.setPendingActionType("RESCHEDULE");
                    conversation.setPendingDate(val.suggestedDate());
                    conversation.setPendingSlot(val.suggestedSlot());
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    conversation.setLastAction("INVALID_DATE_SUGGESTED_ALT");
                    String hint = switch (val.reasonCode()) {
                        case INVALID_SLOT -> "INVALID_SLOT";
                        case PAST_CUTOFF -> "PAST_CUTOFF";
                        default -> "INVALID_DATE";
                    };
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), hint, scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), val.suggestedDate(), val.suggestedSlot(),
                            recentHistory, conversation.getContextSummary(), profileNote,
                            conversation.getStatus().name(), shipmentCtx, decision);
                } else if (matchesPendingOffer(conversation, requestedDate, val.suggestedSlot()) && decision.customerAgreed()) {
                    reply = safeExecuteReattempt(conversation, shipment, requestedDate, val.suggestedSlot(),
                            scrub.sanitizedText(), recentHistory, profileNote, shipmentCtx, decision);
                } else {
                    conversation.setPendingActionType("RESCHEDULE");
                    conversation.setPendingDate(requestedDate);
                    conversation.setPendingSlot(val.suggestedSlot());
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    conversation.setLastAction("ASKED_RESCHEDULE_CONFIRM");
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "ASK_RESCHEDULE_CONFIRM", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), requestedDate, val.suggestedSlot(),
                            recentHistory, conversation.getContextSummary(), profileNote,
                            conversation.getStatus().name(), shipmentCtx, decision);
                }
            }
            case "ADDRESS_UPDATE" -> {
                requestAddressCard = true;
                conversation.setStatus(ConversationStatus.COLLECTING_DETAILS);
                conversation.setPendingActionType("ADDRESS_UPDATE");
                conversation.setLastAction("REQUESTED_ADDRESS_CARD");
                // If customer ALSO mentioned a delivery day (multi-request), capture preferred date/slot in state!
                if (rawLower.contains("tomorrow") || rawLower.contains("kal") || rawLower.contains("day after") || rawLower.contains("parso")) {
                    LocalDate prefDate = dateValidator.parseRequestedDate(rawLower);
                    String prefSlot = dateValidator.parseRequestedSlot(rawLower);
                    DeliveryDateValidator.ValidationResult val = dateValidator.validate(prefDate, prefSlot);
                    conversation.setPendingDate(val.valid() ? prefDate : val.suggestedDate());
                    conversation.setPendingSlot(val.suggestedSlot());
                }
                reply = geminiConversationService.templateReply(
                        conversation.getLanguage(), "REQUEST_ADDRESS_CARD", shipment.getAwb(), null, null);
            }
            case "SWITCH_TO_PREPAID" -> {
                if ("PREPAID_SWITCH".equals(conversation.getPendingActionType()) && decision.customerAgreed()) {
                    reply = safeExecutePrepaid(conversation, shipment, scrub.sanitizedText(),
                            recentHistory, profileNote, shipmentCtx, decision);
                } else {
                    conversation.setPendingActionType("PREPAID_SWITCH");
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    conversation.setLastAction("OFFERED_PREPAID");
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "OFFER_PREPAID", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), null, null,
                            recentHistory, conversation.getContextSummary(), profileNote,
                            conversation.getStatus().name(), shipmentCtx, decision);
                }
            }
            case "REFUSE_DELIVERY" -> {
                conversation.setPendingActionType("RTO_CONFIRM");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("ASKED_RTO_CONFIRM");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "CONFIRM_REFUSAL", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), null, null,
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "ORDER_NOT_RECOGNIZED" -> {
                conversation.setPendingActionType("RTO_CONFIRM");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("VERIFYING_ORDER_OWNERSHIP");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "VERIFY_ORDER", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), null, null,
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "NO_PROMISE" -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("DECLINED_PROMISE");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "NO_PROMISE", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening",
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "REDIRECT" -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("REDIRECTED_TO_DELIVERY");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "REDIRECT", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening",
                        recentHistory, conversation.getContextSummary(), profileNote,
                        conversation.getStatus().name(), shipmentCtx, decision);
            }
            case "AFFIRMATIVE" -> {
                if (conversation.getStatus() == ConversationStatus.RESOLVED && conversation.getPendingActionType() == null) {
                    reply = geminiConversationService.templateReply(
                            conversation.getLanguage(), "REATTEMPT_CONFIRMED", shipment.getAwb(),
                            shipment.getScheduledDate(), shipment.getScheduledSlot());
                } else if (conversation.getPendingActionType() != null) {
                    reply = executePendingAction(conversation, shipment, scrub.sanitizedText(),
                            recentHistory, profileNote, shipmentCtx, decision);
                } else {
                    LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                    conversation.setLastAction("CLARIFICATION_SENT");
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "CLARIFY_AMBIGUOUS", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), next, "evening",
                            recentHistory, conversation.getContextSummary(), profileNote,
                            conversation.getStatus().name(), shipmentCtx, decision);
                }
            }
            default -> {
                if (conversation.getStatus() == ConversationStatus.RESOLVED && conversation.getPendingActionType() == null
                        && (decision.customerAgreed() || "REATTEMPT_SCHEDULED".equals(conversation.getLastAction()))) {
                    reply = geminiConversationService.templateReply(
                            conversation.getLanguage(), "REATTEMPT_CONFIRMED", shipment.getAwb(),
                            shipment.getScheduledDate(), shipment.getScheduledSlot());
                } else {
                    LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                    if (conversation.getStatus() != ConversationStatus.RESOLVED) {
                        conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                        conversation.setLastAction("CLARIFICATION_SENT");
                    }
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(),
                            conversation.getStatus() == ConversationStatus.RESOLVED ? "OPEN_CONVERSATION" : "CLARIFY_AMBIGUOUS",
                            scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), next, "evening",
                            recentHistory, conversation.getContextSummary(), profileNote,
                            conversation.getStatus().name(), shipmentCtx, decision);
                }
            }
        }

        conversation.setLastOutboundAt(Instant.now());
        conversationRepository.save(conversation);
        Message out = messageRepository.save(new Message(
                conversation, MessageSender.AI_AGENT, reply, false, "",
                MessageType.TEXT, null, decision.intent(), decision.sentiment(),
                decision.processingMethod().name()));
        recordHybridLatency(decision, startNs);
        return new OrchestrationOutcome(conversation, out, requestAddressCard, decision, buildInteractiveButtons(conversation));
    }

    @Transactional
    public OrchestrationOutcome handleStructuredAddress(Conversation conversation, AddressInput input) {
        long startNs = System.nanoTime();
        if (conversation.getStatus() == ConversationStatus.OPTED_OUT) {
            throw new IllegalStateException("Customer is opted out.");
        }
        rescueActionService.updateAddress(conversation, input);
        DecisionResult addrDecision = DecisionResult.javaRule(
                "ADDRESS_UPDATE", "CALM", true, false, 0.0,
                conversation.getLanguage(), "Structured Address Card validated locally without AI (ADR-0003)");
        applyDecisionMetadata(conversation, addrDecision);
        conversationRepository.save(conversation);

        String reply = switch (conversation.getLanguage()) {
            case HI -> "धन्यवाद! आपका नया पता सुरक्षित रूप से अपडेट कर दिया गया है (पिनकोड " + input.pincode() + ")।";
            case TA -> "நன்றி! உங்கள் புதிய முகவரி சரிபார்க்கப்பட்டு புதுப்பிக்கப்பட்டது (பின்கோட் " + input.pincode() + ").";
            default -> "Thanks! Your updated address was verified and saved securely (pincode " + input.pincode() + ").";
        };
        messageRepository.save(new Message(conversation, MessageSender.CUSTOMER,
                "[Structured address submitted locally — pincode " + input.pincode() + ", city " + input.city() + "]",
                true, "ADDRESS_LOCAL_ONLY"));
        Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
        routingMetrics.recordJavaRule(elapsedMs(startNs));
        return new OrchestrationOutcome(conversation, out, false, addrDecision, buildInteractiveButtons(conversation));
    }

    private OrchestrationOutcome handleButtonPayload(Conversation conversation, Shipment shipment,
                                                     String payload, long startNs) {
        LocalDate tomorrow = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
        LocalDate dayAfter = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(2));

        return switch (payload) {
            case "ACTION:PICK_RESCHEDULE_SLOT" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "RESCHEDULE", "CALM", false, false, 0.0,
                        conversation.getLanguage(), "Interactive Reschedule button opened Morning/Afternoon/Evening slot picker (zero AI)");
                conversation.setPendingActionType(null);
                conversation.setPendingDate(tomorrow);
                conversation.setPendingSlot(null);
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("SHOW_SLOT_PICKER");
                yield finishJavaRuleReply(conversation, shipment, d, "PICK_SLOT", tomorrow, null, startNs);
            }
            case "ACTION:RESCHEDULE_SLOT:morning", "ACTION:RESCHEDULE_SLOT:afternoon", "ACTION:RESCHEDULE_SLOT:evening" -> {
                String slot = payload.substring("ACTION:RESCHEDULE_SLOT:".length());
                DeliveryDateValidator.ValidationResult val = dateValidator.validate(tomorrow, slot);
                LocalDate chosenDate = val.valid() ? tomorrow : val.suggestedDate();
                String chosenSlot = val.suggestedSlot();
                DecisionResult d = DecisionResult.javaRule(
                        "RESCHEDULE", "CALM", true, false, 0.0,
                        conversation.getLanguage(), "Interactive slot button (" + chosenSlot + ") validated by Java rule (zero AI)");
                conversation.setPendingActionType("RESCHEDULE");
                conversation.setPendingDate(chosenDate);
                conversation.setPendingSlot(chosenSlot);
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("ASKED_RESCHEDULE_CONFIRM");
                yield finishJavaRuleReply(conversation, shipment, d, "ASK_RESCHEDULE_CONFIRM", chosenDate, chosenSlot, startNs);
            }
            case "ACTION:RESCHEDULE_TOMORROW_EVE" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "RESCHEDULE", "CALM", true, false, 0.0,
                        conversation.getLanguage(), "Interactive button payload validated by Java rule (zero AI)");
                conversation.setPendingActionType("RESCHEDULE");
                conversation.setPendingDate(tomorrow);
                conversation.setPendingSlot("evening");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("ASKED_RESCHEDULE_CONFIRM");
                yield finishJavaRuleReply(conversation, shipment, d, "ASK_RESCHEDULE_CONFIRM", tomorrow, "evening", startNs);
            }
            case "ACTION:RESCHEDULE_DAY_AFTER_MORN" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "RESCHEDULE", "CALM", true, false, 0.0,
                        conversation.getLanguage(), "Interactive button payload validated by Java rule (zero AI)");
                conversation.setPendingActionType("RESCHEDULE");
                conversation.setPendingDate(dayAfter);
                conversation.setPendingSlot("morning");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("ASKED_RESCHEDULE_CONFIRM");
                yield finishJavaRuleReply(conversation, shipment, d, "ASK_RESCHEDULE_CONFIRM", dayAfter, "morning", startNs);
            }
            case "ACTION:ADDRESS_CARD" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "ADDRESS_UPDATE", "CALM", false, false, 0.0,
                        conversation.getLanguage(), "Interactive Address Card button handled by Java rule (zero AI)");
                applyDecisionMetadata(conversation, d);
                conversation.setStatus(ConversationStatus.COLLECTING_DETAILS);
                conversation.setPendingActionType("ADDRESS_UPDATE");
                conversation.setLastAction("REQUESTED_ADDRESS_CARD");
                conversation.setLastOutboundAt(Instant.now());
                conversationRepository.save(conversation);
                String reply = geminiConversationService.templateReply(
                        conversation.getLanguage(), "REQUEST_ADDRESS_CARD", shipment.getAwb(), null, null);
                Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
                routingMetrics.recordJavaRule(elapsedMs(startNs));
                yield new OrchestrationOutcome(conversation, out, true, d, buildInteractiveButtons(conversation));
            }
            case "ACTION:SWITCH_PREPAID" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "SWITCH_TO_PREPAID", "CALM", false, false, 0.0,
                        conversation.getLanguage(), "Interactive Prepaid button handled by Java rule (zero AI)");
                conversation.setPendingActionType("PREPAID_SWITCH");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("OFFERED_PREPAID");
                yield finishJavaRuleReply(conversation, shipment, d, "OFFER_PREPAID", null, null, startNs);
            }
            case "ACTION:CONFIRM_PENDING" -> {
                if (conversation.getPendingActionType() == null) {
                    DecisionResult d = DecisionResult.javaRule(
                            "CLARIFY_AMBIGUOUS", "CALM", false, false, 0.0,
                            conversation.getLanguage(), "Confirm button clicked with no pending action; requesting clarification");
                    yield finishJavaRuleReply(conversation, shipment, d, "CLARIFY_AMBIGUOUS", tomorrow, "evening", startNs);
                }
                DecisionResult d = DecisionResult.javaRule(
                        "CONFIRM_PENDING", "CALM", true, false, 0.0,
                        conversation.getLanguage(), "Interactive Confirm button validated against pending action " + conversation.getPendingActionType());
                applyDecisionMetadata(conversation, d);
                String reply = executePendingAction(conversation, shipment, "", "", "", "", d);
                conversation.setLastOutboundAt(Instant.now());
                conversationRepository.save(conversation);
                Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
                routingMetrics.recordJavaRule(elapsedMs(startNs));
                yield new OrchestrationOutcome(conversation, out, false, d, buildInteractiveButtons(conversation));
            }
            case "ACTION:CANCEL_RTO" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "REFUSE_DELIVERY", "CALM", false, false, 0.1,
                        conversation.getLanguage(), "Interactive Cancel button requests explicit RTO confirmation");
                conversation.setPendingActionType("RTO_CONFIRM");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("ASKED_RTO_CONFIRM");
                yield finishJavaRuleReply(conversation, shipment, d, "CONFIRM_REFUSAL", null, null, startNs);
            }
            case "ACTION:TALK_TO_HUMAN" -> {
                DecisionResult d = DecisionResult.javaRule(
                        "REQUEST_HUMAN", "CALM", false, true, 0.9,
                        conversation.getLanguage(), "Interactive Human Agent button paused AI for Ops Desk");
                applyDecisionMetadata(conversation, d);
                conversation.setStatus(ConversationStatus.ESCALATED);
                conversation.setAiPaused(true);
                conversation.setLastAction("ESCALATED_TO_HUMAN");
                shipment.setShipmentStatus(ShipmentStatus.ESCALATED);
                shipmentRepository.save(shipment);
                conversationRepository.save(conversation);
                timelineService.record(shipment, ShipmentEventType.ESCALATED_HUMAN, "Customer clicked Talk to Human button.");
                String reply = geminiConversationService.templateReply(
                        conversation.getLanguage(), "ESCALATE_APOLOGY", shipment.getAwb(), null, null);
                Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
                routingMetrics.recordJavaRule(elapsedMs(startNs));
                yield new OrchestrationOutcome(conversation, out, false, d, List.of());
            }
            default -> null;
        };
    }

    private OrchestrationOutcome finishJavaRuleReply(Conversation conversation, Shipment shipment,
                                                     DecisionResult decision, String templateKey,
                                                     LocalDate date, String slot, long startNs) {
        applyDecisionMetadata(conversation, decision);
        conversation.setLastOutboundAt(Instant.now());
        conversationRepository.save(conversation);
        String reply = geminiConversationService.templateReply(
                conversation.getLanguage(), templateKey, shipment.getAwb(), date, slot);
        Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
        routingMetrics.recordJavaRule(elapsedMs(startNs));
        return new OrchestrationOutcome(conversation, out, false, decision, buildInteractiveButtons(conversation));
    }

    public List<Map<String, String>> buildInteractiveButtons(Conversation c) {
        if (c.getStatus() == ConversationStatus.OPTED_OUT || c.isAiPaused()) {
            return List.of();
        }
        if ("SHOW_SLOT_PICKER".equals(c.getLastAction())) {
            return List.of(
                    Map.of("label", "Morning", "message", "Morning slot", "payload", "ACTION:RESCHEDULE_SLOT:morning"),
                    Map.of("label", "Afternoon", "message", "Afternoon slot", "payload", "ACTION:RESCHEDULE_SLOT:afternoon"),
                    Map.of("label", "Evening", "message", "Evening slot", "payload", "ACTION:RESCHEDULE_SLOT:evening"),
                    Map.of("label", "Cancel", "message", "Cancel delivery", "payload", "ACTION:CANCEL_RTO")
            );
        }
        if (c.getStatus() == ConversationStatus.WAITING_FOR_CONFIRMATION && c.getPendingActionType() != null) {
            return List.of(
                    Map.of("label", "Confirm", "message", "Yes, confirm please", "payload", "ACTION:CONFIRM_PENDING"),
                    Map.of("label", "Change slot", "message", "Reschedule to another slot", "payload", "ACTION:PICK_RESCHEDULE_SLOT"),
                    Map.of("label", "Cancel", "message", "Cancel delivery", "payload", "ACTION:CANCEL_RTO"),
                    Map.of("label", "Talk to human", "message", "Connect me to a support agent", "payload", "ACTION:TALK_TO_HUMAN")
            );
        }
        if ("TMS_SLOT_REJECTED_MAX_RETRIES".equals(c.getLastAction())) {
            return List.of(
                    Map.of("label", "Talk to human", "message", "Connect me to a support agent", "payload", "ACTION:TALK_TO_HUMAN"),
                    Map.of("label", "Cancel", "message", "Cancel delivery", "payload", "ACTION:CANCEL_RTO"),
                    Map.of("label", "Update address", "message", "I need to update my address", "payload", "ACTION:ADDRESS_CARD"),
                    Map.of("label", "Pay online", "message", "Switch to online prepaid payment", "payload", "ACTION:SWITCH_PREPAID")
            );
        }
        if (c.getStatus() == ConversationStatus.RESOLVED) {
            return List.of(
                    Map.of("label", "Reschedule", "message", "Reschedule delivery", "payload", "ACTION:PICK_RESCHEDULE_SLOT"),
                    Map.of("label", "Talk to human", "message", "Connect me to a support agent", "payload", "ACTION:TALK_TO_HUMAN")
            );
        }
        return List.of(
                Map.of("label", "Reschedule", "message", "Reschedule delivery", "payload", "ACTION:PICK_RESCHEDULE_SLOT"),
                Map.of("label", "Cancel", "message", "Cancel delivery", "payload", "ACTION:CANCEL_RTO"),
                Map.of("label", "Update address", "message", "I need to update my address", "payload", "ACTION:ADDRESS_CARD"),
                Map.of("label", "Pay online", "message", "Switch to online prepaid payment", "payload", "ACTION:SWITCH_PREPAID")
        );
    }

    private String executePendingAction(Conversation conversation, Shipment shipment, String sanitizedMsg,
                                        String recentHistory, String profileNote, String shipmentCtx, DecisionResult decision) {
        String pending = conversation.getPendingActionType();
        if ("RESCHEDULE".equals(pending)) {
            LocalDate date = conversation.getPendingDate() != null
                    ? conversation.getPendingDate()
                    : dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
            String slot = conversation.getPendingSlot() != null ? conversation.getPendingSlot() : "evening";
            DeliveryDateValidator.ValidationResult recheck = dateValidator.validate(date, slot);
            if (!recheck.valid()) {
                conversation.setPendingDate(recheck.suggestedDate());
                conversation.setPendingSlot(recheck.suggestedSlot());
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("STALE_OFFER_REVALIDATED");
                String hint = switch (recheck.reasonCode()) {
                    case INVALID_SLOT -> "INVALID_SLOT";
                    case PAST_CUTOFF -> "PAST_CUTOFF";
                    default -> "INVALID_DATE";
                };
                return geminiConversationService.templateReply(
                        conversation.getLanguage(), hint, shipment.getAwb(),
                        recheck.suggestedDate(), recheck.suggestedSlot());
            }
            return safeExecuteReattempt(conversation, shipment, date, recheck.suggestedSlot(),
                    sanitizedMsg, recentHistory, profileNote, shipmentCtx, decision);
        }
        if ("PREPAID_SWITCH".equals(pending)) {
            return safeExecutePrepaid(conversation, shipment, sanitizedMsg, recentHistory, profileNote, shipmentCtx, decision);
        }
        if ("RTO_CONFIRM".equals(pending)) {
            var res = rescueActionService.confirmRto(conversation, "CUSTOMER_CONFIRMED_REFUSAL");
            if (!res.success()) {
                return geminiConversationService.templateReply(
                        conversation.getLanguage(), "TMS_WRITE_FAILED", shipment.getAwb(), null, null);
            }
            return geminiConversationService.templateReply(
                    conversation.getLanguage(), "RTO_CONFIRMED", shipment.getAwb(), null, null);
        }
        return geminiConversationService.templateReply(
                conversation.getLanguage(), "CLARIFY_AMBIGUOUS", shipment.getAwb(),
                dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1)), "evening");
    }

    private String safeExecuteReattempt(Conversation conversation, Shipment shipment, LocalDate date, String slot,
                                        String sanitizedMsg, String recentHistory, String profileNote,
                                        String shipmentCtx, DecisionResult decision) {
        var res = rescueActionService.confirmReattempt(conversation, date, slot);
        if (!res.success()) {
            String mode = res.mode() != null ? res.mode() : "";
            if ("UNSERVICEABLE_PINCODE".equals(mode)) {
                conversation.setPendingActionType("ADDRESS_UPDATE");
                conversation.setStatus(ConversationStatus.COLLECTING_DETAILS);
                return geminiConversationService.templateReply(
                        conversation.getLanguage(), "UNSERVICEABLE_PINCODE", shipment.getAwb(), null, null);
            }
            if ("COD_UNAVAILABLE".equals(mode)) {
                conversation.setPendingActionType("PREPAID_SWITCH");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                return geminiConversationService.templateReply(
                        conversation.getLanguage(), "COD_UNAVAILABLE", shipment.getAwb(), null, null);
            }
            if ("CONFLICT_409".equals(mode) || "REJECTED_422".equals(mode)) {
                String tmsDetail = res.message() != null && !res.message().isBlank() ? res.message() : "no detail";
                timelineService.record(shipment, ShipmentEventType.TMS_ERROR,
                        "Reattempt rejected (" + mode + ") for " + date + " " + slot + ": " + tmsDetail);

                boolean alreadyRetried = "TMS_SLOT_REJECTED_ALT_OFFERED".equals(conversation.getLastAction());
                LocalDate altDate = dateValidator.nextValidDate(date.plusDays(1));
                LocalDate maxWindow = LocalDate.now(IST).plusDays(3);
                if (alreadyRetried || altDate.isAfter(maxWindow)) {
                    conversation.setPendingActionType(null);
                    conversation.setPendingDate(null);
                    conversation.setPendingSlot(null);
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                    conversation.setLastAction("TMS_SLOT_REJECTED_MAX_RETRIES");
                    return geminiConversationService.templateReply(
                            conversation.getLanguage(), "TMS_WRITE_FAILED", shipment.getAwb(), date, slot);
                }
                DeliveryDateValidator.ValidationResult altCheck = dateValidator.validate(altDate, "morning");
                conversation.setPendingActionType("RESCHEDULE");
                conversation.setPendingDate(altCheck.suggestedDate());
                conversation.setPendingSlot(altCheck.suggestedSlot());
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("TMS_SLOT_REJECTED_ALT_OFFERED");
                return geminiConversationService.templateReply(
                        conversation.getLanguage(), "TMS_SLOT_REJECTED", shipment.getAwb(),
                        altCheck.suggestedDate(), altCheck.suggestedSlot());
            }
            return geminiConversationService.templateReply(
                    conversation.getLanguage(), "TMS_WRITE_FAILED", shipment.getAwb(), date, slot);
        }
        return geminiConversationService.generateReply(
                conversation.getLanguage(), "REATTEMPT_CONFIRMED", sanitizedMsg,
                shipment.getAwb(), shipment.getReasonCode(), date, slot,
                recentHistory, conversation.getContextSummary(), profileNote,
                conversation.getStatus().name(), shipmentCtx, decision);
    }

    private String safeExecutePrepaid(Conversation conversation, Shipment shipment,
                                      String sanitizedMsg, String recentHistory, String profileNote,
                                      String shipmentCtx, DecisionResult decision) {
        var res = rescueActionService.switchToPrepaid(conversation);
        if (!res.success()) {
            return geminiConversationService.templateReply(
                    conversation.getLanguage(), "TMS_WRITE_FAILED", shipment.getAwb(), null, null);
        }
        String link = res.paymentLink();
        if (link != null && !link.isBlank()) {
            return switch (conversation.getLanguage()) {
                case HI -> "आपका शिपमेंट (" + shipment.getAwb() + ") Prepaid Pending में बदल दिया गया है। कृपया नीचे दिए गए लिंक से ऑनलाइन भुगतान पूरा करें:\n"
                        + link + "\nभुगतान की पुष्टि होते ही हम आपकी डिलीवरी शेड्यूल कर देंगे।";
                case TA -> "உங்கள் பார்சல் (" + shipment.getAwb() + ") Prepaid Pending ஆக மாற்றப்பட்டுள்ளது. கீழே உள்ள இணைப்பில் ஆன்லைன் கட்டணத்தை முடிக்கவும்:\n"
                        + link + "\nகட்டணம் உறுதிசெய்யப்பட்டதும் டெலிவரி நேரத்தை திட்டமிடலாம்.";
                default -> "Your shipment (" + shipment.getAwb() + ") has been switched to Prepaid Pending.\n"
                        + "Please complete your online payment using the link below:\n" + link
                        + "\nOnce your payment is confirmed, let us know and we'll schedule your delivery.";
            };
        }
        return geminiConversationService.generateReply(
                conversation.getLanguage(), "PREPAID_CONFIRMED", sanitizedMsg,
                shipment.getAwb(), shipment.getReasonCode(), null, null,
                recentHistory, conversation.getContextSummary(), profileNote,
                conversation.getStatus().name(), shipmentCtx, decision);
    }

    private void applyDecisionMetadata(Conversation conversation, DecisionResult decision) {
        conversation.setCurrentIntent(decision.intent());
        conversation.setLastSentiment(decision.sentiment());
        conversation.setLastIntentConfidence(decision.intentConfidence());
        conversation.setLastEscalationScore(decision.escalationScore());
        conversation.setLastDecisionSource(decision.source());
        conversation.setLastProcessingMethod(decision.processingMethod().name());
        conversation.setLastEmotionSignals(decision.emotionSignals().isEmpty() ? null : String.join(",", decision.emotionSignals()));
        conversation.setLastUrgency(decision.urgency());
        conversation.setLastRoutingReason(decision.routingReason());
    }

    private CustomerProfile getOrCreateProfile(Shipment shipment, Language currentLang) {
        String key = customerProfileKeyService.computeKey(
                shipment.getBrand(),
                shipment.getCustomerPhoneMasked(),
                shipment.getAwb()
        );
        return customerProfileRepository.findByCustomerKey(key)
                .orElseGet(() -> customerProfileRepository.save(new CustomerProfile(key, currentLang)));
    }

    private void recordHybridLatency(DecisionResult decision, long startNs) {
        long ms = elapsedMs(startNs);
        if (decision.processingMethod() == RoutingMethod.GENERATIVE_MODEL) {
            routingMetrics.recordGenerativeCall(ms);
        } else if (decision.processingMethod() == RoutingMethod.JAVA_RULE) {
            routingMetrics.recordJavaRule(ms);
        } else {
            routingMetrics.recordDecisionCall(ms, decision.intentConfidence() < 0.70);
        }
    }

    private long elapsedMs(long startNs) {
        return Math.max(0, (System.nanoTime() - startNs) / 1_000_000L);
    }

    private String findLastAssistantMessage(List<Message> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).getSender() == MessageSender.AI_AGENT) {
                return messages.get(i).getContent();
            }
        }
        return null;
    }

    private String formatRecentHistory(List<Message> messages) {
        int start = Math.max(0, messages.size() - 6);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < messages.size(); i++) {
            Message m = messages.get(i);
            sb.append(m.getSender().name()).append(": ").append(m.getContent()).append('\n');
        }
        return sb.toString().trim();
    }

    private boolean matchesPendingOffer(Conversation conv, LocalDate requestedDate, String requestedSlot) {
        return "RESCHEDULE".equals(conv.getPendingActionType())
                && requestedDate.equals(conv.getPendingDate())
                && requestedSlot.equalsIgnoreCase(conv.getPendingSlot());
    }

    public record OrchestrationOutcome(
            Conversation conversation,
            Message replyMessage,
            boolean showAddressCard,
            DecisionResult decision,
            List<Map<String, String>> interactiveButtons
    ) {}
}
