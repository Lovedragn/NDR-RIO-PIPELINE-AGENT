package com.dellivery.agent;

import com.dellivery.conversation.*;
import com.dellivery.rescue.AddressInput;
import com.dellivery.rescue.DeliveryDateValidator;
import com.dellivery.rescue.RescueActionService;
import com.dellivery.safety.EscalationService;
import com.dellivery.safety.PiiProtectionService;
import com.dellivery.safety.PiiScrubResult;
import com.dellivery.safety.StopDetectionService;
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
import java.util.Locale;

@Service
public class ConversationOrchestrator {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;
    private final ShipmentRepository shipmentRepository;
    private final TmsService tmsService;
    private final StopDetectionService stopDetectionService;
    private final PiiProtectionService piiProtectionService;
    private final EscalationService escalationService;
    private final DecisionClassifier decisionClassifier;
    private final GeminiConversationService geminiConversationService;
    private final DeliveryDateValidator dateValidator;
    private final RescueActionService rescueActionService;
    private final TimelineService timelineService;

    public ConversationOrchestrator(ConversationRepository conversationRepository,
                                    MessageRepository messageRepository,
                                    ShipmentRepository shipmentRepository,
                                    TmsService tmsService,
                                    StopDetectionService stopDetectionService,
                                    PiiProtectionService piiProtectionService,
                                    EscalationService escalationService,
                                    DecisionClassifier decisionClassifier,
                                    GeminiConversationService geminiConversationService,
                                    DeliveryDateValidator dateValidator,
                                    RescueActionService rescueActionService,
                                    TimelineService timelineService) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
        this.shipmentRepository = shipmentRepository;
        this.tmsService = tmsService;
        this.stopDetectionService = stopDetectionService;
        this.piiProtectionService = piiProtectionService;
        this.escalationService = escalationService;
        this.decisionClassifier = decisionClassifier;
        this.geminiConversationService = geminiConversationService;
        this.dateValidator = dateValidator;
        this.rescueActionService = rescueActionService;
        this.timelineService = timelineService;
    }

    @Transactional
    public OrchestrationOutcome sendInitialOutreach(Conversation conversation, Language preferredLanguage) {
        if (conversation.getStatus() == ConversationStatus.OPTED_OUT) {
            return new OrchestrationOutcome(conversation, null, false, null);
        }
        if (preferredLanguage != null) {
            conversation.setLanguage(preferredLanguage);
        }
        Shipment shipment = tmsService.ensureEnriched(conversation.getShipment());
        LocalDate offeredDate = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
        String offeredSlot = "evening";

        String reply = geminiConversationService.templateReply(
                conversation.getLanguage(), "INITIAL_OFFER", shipment.getAwb(), offeredDate, offeredSlot);

        conversation.setPendingActionType("RESCHEDULE");
        conversation.setPendingDate(offeredDate);
        conversation.setPendingSlot(offeredSlot);
        conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
        conversation.setLastAction("INITIAL_OFFER_SENT");
        conversation.setLastOutboundAt(Instant.now());
        conversationRepository.save(conversation);

        Message msg = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
        timelineService.record(shipment, ShipmentEventType.OUTBOUND_INITIAL,
                "Initial NDR rescue message sent in " + conversation.getLanguage().getLabel() + " offering " + offeredDate + " (" + offeredSlot + ").");
        return new OrchestrationOutcome(conversation, msg, false, null);
    }

    @Transactional
    public OrchestrationOutcome handleCustomerMessage(Conversation conversation, String rawText, Language explicitLanguage) {
        Shipment shipment = tmsService.ensureEnriched(conversation.getShipment());

        // Block further processing if already opted out
        if (conversation.getStatus() == ConversationStatus.OPTED_OUT) {
            Message blocked = messageRepository.save(new Message(
                    conversation, MessageSender.SYSTEM,
                    "Customer is opted out. No outbound messages permitted.", false, ""));
            return new OrchestrationOutcome(conversation, blocked, false, null);
        }

        if (explicitLanguage != null) {
            conversation.setLanguage(explicitLanguage);
        }

        // 1. Mandatory local PII scrub BEFORE persisting or calling any AI model (ADR-0001)
        PiiScrubResult scrub = piiProtectionService.scrub(rawText);
        String storedContent = scrub.sanitizedText();
        messageRepository.save(new Message(
                conversation, MessageSender.CUSTOMER, storedContent, scrub.redacted(), scrub.categoriesCsv()));
        conversation.setLastCustomerReplyAt(Instant.now());
        timelineService.record(shipment, ShipmentEventType.CUSTOMER_REPLY, "Customer message received.");
        if (scrub.redacted()) {
            timelineService.record(shipment, ShipmentEventType.PII_SCRUBBED,
                    "Local PII scrub redacted [" + scrub.categoriesCsv() + "] before AI call.");
        }

        // 2. Deterministic STOP / Opt-Out short-circuit — ZERO AI calls
        if (stopDetectionService.isOptOut(rawText)) {
            rescueActionService.enforceOptOut(conversation);
            String ack = geminiConversationService.templateReply(
                    conversation.getLanguage(), "OPT_OUT_ACK", shipment.getAwb(), null, null);
            Message out = messageRepository.save(new Message(conversation, MessageSender.SYSTEM, ack, false, ""));
            conversationRepository.save(conversation);
            return new OrchestrationOutcome(conversation, out, false, null);
        }

        // 3. Respect human takeover pause
        if (conversation.isAiPaused()) {
            conversationRepository.save(conversation);
            return new OrchestrationOutcome(conversation, null, false, null);
        }

        // 4. System One: Decision Classifier (receives ONLY sanitized text!)
        DecisionResult decision = decisionClassifier.classify(
                scrub.sanitizedText(),
                conversation.getLanguage(),
                shipment.getReasonCode(),
                conversation.getPendingActionType()
        );

        conversation.setLanguage(decision.detectedLanguage());
        conversation.setCurrentIntent(decision.intent());
        conversation.setLastSentiment(decision.sentiment());
        conversation.setLastIntentConfidence(decision.intentConfidence());
        conversation.setLastEscalationScore(decision.escalationScore());
        conversation.setLastDecisionSource(decision.source());
        conversation.setContextSummary("Intent=" + decision.intent() + ", Sentiment=" + decision.sentiment()
                + ", Escalation=" + decision.escalationScore() + ", Source=" + decision.source());

        timelineService.record(shipment, ShipmentEventType.AI_DECISION,
                "System One (" + decision.source() + "): intent=" + decision.intent()
                        + " (" + Math.round(decision.intentConfidence() * 100) + "%), sentiment="
                        + decision.sentiment() + ", escalation=" + decision.escalationScore());

        // 5. Escalation / Abusive guard
        if (escalationService.shouldEscalate(decision)) {
            boolean abusive = escalationService.isAbusive(decision);
            String actionHint = abusive ? "CLOSE_ABUSIVE" : "ESCALATE_APOLOGY";
            String reply = geminiConversationService.generateReply(
                    conversation.getLanguage(), actionHint, scrub.sanitizedText(),
                    shipment.getAwb(), shipment.getReasonCode(), null, null);

            conversation.setStatus(ConversationStatus.ESCALATED);
            conversation.setAiPaused(true);
            conversation.setLastAction(abusive ? "ABUSIVE_CLOSED_ESCALATED" : "ESCALATED_TO_HUMAN");
            shipment.setShipmentStatus(ShipmentStatus.ESCALATED);
            shipmentRepository.save(shipment);
            conversationRepository.save(conversation);

            timelineService.record(shipment, ShipmentEventType.ESCALATED_HUMAN,
                    "Escalated to human desk (sentiment=" + decision.sentiment() + ", score=" + decision.escalationScore() + ").");
            Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
            return new OrchestrationOutcome(conversation, out, false, decision);
        }

        // 6. Route intent through Java rules + System Two reply
        String rawLower = rawText == null ? "" : rawText.toLowerCase(Locale.ROOT);
        boolean requestAddressCard = false;
        String reply;

        switch (decision.intent()) {
            case "CONFIRM_PENDING" -> reply = executePendingAction(conversation, shipment, scrub.sanitizedText());
            case "RESCHEDULE" -> {
                LocalDate requestedDate = dateValidator.parseRequestedDate(rawLower);
                String requestedSlot = dateValidator.parseRequestedSlot(rawLower);
                DeliveryDateValidator.ValidationResult val = dateValidator.validate(requestedDate, requestedSlot);

                if (!val.valid()) {
                    conversation.setPendingActionType("RESCHEDULE");
                    conversation.setPendingDate(val.suggestedDate());
                    conversation.setPendingSlot(val.suggestedSlot());
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    conversation.setLastAction("INVALID_DATE_SUGGESTED_ALT");
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "INVALID_DATE", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), val.suggestedDate(), val.suggestedSlot());
                } else if (matchesPendingOffer(conversation, requestedDate, val.suggestedSlot()) && decision.customerAgreed()) {
                    // 1-turn confirm rule: customer explicitly accepted concrete agent offer
                    rescueActionService.confirmReattempt(conversation, requestedDate, val.suggestedSlot());
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "REATTEMPT_CONFIRMED", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), requestedDate, val.suggestedSlot());
                } else {
                    // 2-turn confirm rule: customer proposed new slot -> repeat & ask confirmation
                    conversation.setPendingActionType("RESCHEDULE");
                    conversation.setPendingDate(requestedDate);
                    conversation.setPendingSlot(val.suggestedSlot());
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    conversation.setLastAction("ASKED_RESCHEDULE_CONFIRM");
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "ASK_RESCHEDULE_CONFIRM", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), requestedDate, val.suggestedSlot());
                }
            }
            case "ADDRESS_UPDATE" -> {
                requestAddressCard = true;
                conversation.setStatus(ConversationStatus.COLLECTING_DETAILS);
                conversation.setPendingActionType("ADDRESS_UPDATE");
                conversation.setLastAction("REQUESTED_ADDRESS_CARD");
                reply = geminiConversationService.templateReply(
                        conversation.getLanguage(), "REQUEST_ADDRESS_CARD", shipment.getAwb(), null, null);
            }
            case "SWITCH_TO_PREPAID" -> {
                if ("PREPAID_SWITCH".equals(conversation.getPendingActionType()) && decision.customerAgreed()) {
                    rescueActionService.switchToPrepaid(conversation);
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "PREPAID_CONFIRMED", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), null, null);
                } else {
                    conversation.setPendingActionType("PREPAID_SWITCH");
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    conversation.setLastAction("OFFERED_PREPAID");
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "OFFER_PREPAID", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), null, null);
                }
            }
            case "REFUSE_DELIVERY" -> {
                conversation.setPendingActionType("RTO_CONFIRM");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("ASKED_RTO_CONFIRM");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "CONFIRM_REFUSAL", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), null, null);
            }
            case "ORDER_NOT_RECOGNIZED" -> {
                conversation.setPendingActionType("RTO_CONFIRM");
                conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                conversation.setLastAction("VERIFYING_ORDER_OWNERSHIP");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "VERIFY_ORDER", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), null, null);
            }
            case "NO_PROMISE" -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("DECLINED_PROMISE");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "NO_PROMISE", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening");
            }
            case "REDIRECT" -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("REDIRECTED_TO_DELIVERY");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "REDIRECT", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening");
            }
            case "AFFIRMATIVE" -> {
                if (conversation.getStatus() == ConversationStatus.RESOLVED && conversation.getPendingActionType() == null) {
                    reply = geminiConversationService.templateReply(
                            conversation.getLanguage(), "REATTEMPT_CONFIRMED", shipment.getAwb(),
                            shipment.getScheduledDate(), shipment.getScheduledSlot());
                } else if (conversation.getPendingActionType() != null) {
                    reply = executePendingAction(conversation, shipment, scrub.sanitizedText());
                } else {
                    LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                    conversation.setPendingActionType("RESCHEDULE");
                    conversation.setPendingDate(next);
                    conversation.setPendingSlot("evening");
                    conversation.setStatus(ConversationStatus.WAITING_FOR_CONFIRMATION);
                    reply = geminiConversationService.generateReply(
                            conversation.getLanguage(), "ASK_RESCHEDULE_CONFIRM", scrub.sanitizedText(),
                            shipment.getAwb(), shipment.getReasonCode(), next, "evening");
                }
            }
            default -> {
                LocalDate next = dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
                conversation.setStatus(ConversationStatus.WAITING_FOR_CUSTOMER);
                conversation.setLastAction("CLARIFICATION_SENT");
                reply = geminiConversationService.generateReply(
                        conversation.getLanguage(), "DEFAULT", scrub.sanitizedText(),
                        shipment.getAwb(), shipment.getReasonCode(), next, "evening");
            }
        }

        conversation.setLastOutboundAt(Instant.now());
        conversationRepository.save(conversation);
        Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
        return new OrchestrationOutcome(conversation, out, requestAddressCard, decision);
    }

    @Transactional
    public OrchestrationOutcome handleStructuredAddress(Conversation conversation, AddressInput input) {
        if (conversation.getStatus() == ConversationStatus.OPTED_OUT) {
            throw new IllegalStateException("Customer is opted out.");
        }
        rescueActionService.updateAddress(conversation, input);
        conversationRepository.save(conversation);

        String reply = switch (conversation.getLanguage()) {
            case HI -> "धन्यवाद! आपका नया पता सुरक्षित रूप से अपडेट कर दिया गया है (पिनकोड " + input.pincode() + ")।";
            case HINGLISH -> "Thanks! Aapka updated address verify karke TMS mein save kar diya gaya hai (pincode " + input.pincode() + ").";
            case TA -> "நன்றி! உங்கள் புதிய முகவரி சரிபார்க்கப்பட்டு புதுப்பிக்கப்பட்டது (பின்கோட் " + input.pincode() + ").";
            default -> "Thanks! Your updated address was verified and saved securely (pincode " + input.pincode() + ").";
        };
        messageRepository.save(new Message(conversation, MessageSender.CUSTOMER,
                "[Structured address submitted locally — pincode " + input.pincode() + ", city " + input.city() + "]",
                true, "ADDRESS_LOCAL_ONLY"));
        Message out = messageRepository.save(new Message(conversation, MessageSender.AI_AGENT, reply, false, ""));
        return new OrchestrationOutcome(conversation, out, false, null);
    }

    private String executePendingAction(Conversation conversation, Shipment shipment, String sanitizedMsg) {
        String pending = conversation.getPendingActionType();
        if ("RESCHEDULE".equals(pending)) {
            LocalDate date = conversation.getPendingDate() != null
                    ? conversation.getPendingDate()
                    : dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1));
            String slot = conversation.getPendingSlot() != null ? conversation.getPendingSlot() : "evening";
            rescueActionService.confirmReattempt(conversation, date, slot);
            return geminiConversationService.generateReply(
                    conversation.getLanguage(), "REATTEMPT_CONFIRMED", sanitizedMsg,
                    shipment.getAwb(), shipment.getReasonCode(), date, slot);
        }
        if ("PREPAID_SWITCH".equals(pending)) {
            rescueActionService.switchToPrepaid(conversation);
            return geminiConversationService.generateReply(
                    conversation.getLanguage(), "PREPAID_CONFIRMED", sanitizedMsg,
                    shipment.getAwb(), shipment.getReasonCode(), null, null);
        }
        if ("RTO_CONFIRM".equals(pending)) {
            rescueActionService.confirmRto(conversation, "CUSTOMER_CONFIRMED_REFUSAL");
            return geminiConversationService.generateReply(
                    conversation.getLanguage(), "RTO_CONFIRMED", sanitizedMsg,
                    shipment.getAwb(), shipment.getReasonCode(), null, null);
        }
        return geminiConversationService.templateReply(
                conversation.getLanguage(), "DEFAULT", shipment.getAwb(),
                dateValidator.nextValidDate(LocalDate.now(IST).plusDays(1)), "evening");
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
            DecisionResult decision
    ) {}
}
