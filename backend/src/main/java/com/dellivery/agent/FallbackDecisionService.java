package com.dellivery.agent;

import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic multilingual System One fallback classifier (EN / HI / TA).
 * Supplies structured intent, sentiment, emotion signals, urgency, ambiguity, and
 * Level-3 escalation flags when Gemini Decision 2 Preview is unavailable or unconfigured.
 */
@Service
public class FallbackDecisionService {

    public DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason, String pendingAction) {
        return classify(sanitizedMessage, currentLanguage, ndrReason, pendingAction, null);
    }

    public DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason,
                                   String pendingAction, String lastAssistantMessage) {
        String text = sanitizedMessage == null ? "" : sanitizedMessage.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        Language lang = detectLanguage(text, currentLanguage);

        List<String> emotions = detectEmotions(lower);
        String urgency = detectUrgency(lower);
        boolean hasBirthdayOrSpecialOccasion = containsAny(lower, "birthday", "wedding", "anniversary", "gift",
                "urgent", "emergency", "medicine", "hospital", "flight", "travel",
                "जन्मदिन", "शादी", "जरूरी", "பிறந்தநாள்", "அவசரம்");
        boolean complainsAboutCourier = containsAny(lower, "delivery man", "delivery boy", "courier",
                "rider", "he cancelled", "he canceled", "he didn't answer", "didnt answer",
                "didn't pick", "wasted my time", "wait 10", "waited", "called him", "rude", "never came",
                "called you ten times", "ten times", "still waiting", "kaha hai", "der ho gayi",
                "डिलीवरी बॉय", "लेट", "கூரியர்");

        // 1. Abusive detection -> polite close, zero TMS writes
        if (containsAny(lower, "idiot", "stupid", "scam", "fraud", "chor", "bakwas", "worst", "nonsense",
                "rubbish", "useless", "cheat", "go to hell", "pagal", "bekaar", "bekar", "dimaag mat",
                "मुर्ख", "धोखा", "बेकार", "परेशान मत करो", "ஏமாற்று", "பயனற்றவர்கள்", "தொல்லை")) {
            return new DecisionResult(
                    "COMPLAINT_ABUSIVE", 0.91,
                    Map.of("COMPLAINT_ABUSIVE", 0.91, "GENERAL_QUERY", 0.09),
                    "ABUSIVE", Map.of("ABUSIVE", 0.93, "ANGRY", 0.06, "CALM", 0.01),
                    false, true, 0.96, lang, "FALLBACK_RULES",
                    merge(emotions, "ANGER"), "HIGH", false, false,
                    "Abusive message detected; close politely and pause automation",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 2. Conflicting intent in same message (e.g., "yes deliver tomorrow wait no cancel it")
        boolean mentionsAgreeOrSlot = containsAny(lower, "deliver tomorrow", "tomorrow", "yes", "haan", "kal", "reattempt");
        boolean mentionsRefuse = containsAny(lower, "don't want", "dont want", "cancel it", "return it", "nahi chahiye");
        if (mentionsAgreeOrSlot && mentionsRefuse && !complainsAboutCourier) {
            return new DecisionResult(
                    "CLARIFY_CONFLICT", 0.45,
                    Map.of("CLARIFY_CONFLICT", 0.45, "RESCHEDULE", 0.30, "REFUSE_DELIVERY", 0.25),
                    "CONFUSED", Map.of("CONFUSED", 0.68, "FRUSTRATED", 0.22, "CALM", 0.10),
                    false, false, 0.30, lang, "FALLBACK_RULES",
                    merge(emotions, "CONFUSION"), urgency, true, true,
                    "Conflicting reschedule and cancellation signals; route to generative clarification",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 3. Multi-request message: address update + delivery reschedule together
        boolean asksAddress = containsAny(lower, "[address]", "[pincode]", "address", "wrong address",
                "change address", "update address", "pata", "galat pata", "location", "landmark", "pincode", "flat ",
                "पता", "एड्रेस", "முகவரி");
        boolean asksReschedule = containsAny(lower, "tomorrow", "day after", "today", "evening", "morning", "afternoon",
                "reschedule", "next day", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
                "kal", "parso", "aaj", "shaam", "subah", "dopahar", "bhej do", "deliver",
                "कल", "परसों", "आज", "शाम", "सुबह", "दोपहर", "நாளை", "மாலை", "காலை", "மதியம்");
        if (asksAddress && asksReschedule) {
            return new DecisionResult(
                    "ADDRESS_UPDATE", 0.86,
                    Map.of("ADDRESS_UPDATE", 0.86, "RESCHEDULE", 0.14),
                    "CALM", Map.of("CALM", 0.85, "FRUSTRATED", 0.10, "CONFUSED", 0.05),
                    false, false, 0.12, lang, "FALLBACK_RULES",
                    emotions, urgency, false, true,
                    "Multi-request message (address update + reschedule); route to generative extraction + Java validation",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 4. Emotional complaint / special occasion / urgency -> MUST NOT be mistaken for RTO cancellation!
        if (hasBirthdayOrSpecialOccasion || complainsAboutCourier) {
            boolean explicitHuman = requestsHumanAgent(lower);
            boolean highAnger = containsAny(lower, "called you ten times", "ten times!", "why haven't you delivered");
            if (explicitHuman || (highAnger && !hasBirthdayOrSpecialOccasion)) {
                return new DecisionResult(
                        "REQUEST_HUMAN", 0.89,
                        Map.of("REQUEST_HUMAN", 0.89, "EMOTIONAL_COMPLAINT", 0.11),
                        "ANGRY", Map.of("ANGRY", 0.86, "FRUSTRATED", 0.12, "CALM", 0.02),
                        false, true, 0.90, lang, "FALLBACK_RULES",
                        merge(emotions, "FRUSTRATION"), "HIGH", false, true,
                        "High-frustration complaint requesting attention; escalate with empathetic generative reply",
                        RoutingMethod.GENERATIVE_MODEL
                );
            }
            return new DecisionResult(
                    "EMOTIONAL_COMPLAINT", 0.84,
                    Map.of("EMOTIONAL_COMPLAINT", 0.84, "RESCHEDULE", 0.14, "GENERAL_QUERY", 0.02),
                    "FRUSTRATED", Map.of("FRUSTRATED", 0.78, "ANGRY", 0.15, "CALM", 0.07),
                    false, false, 0.42, lang, "FALLBACK_RULES",
                    hasBirthdayOrSpecialOccasion ? merge(emotions, "URGENCY") : merge(emotions, "FRUSTRATION"),
                    hasBirthdayOrSpecialOccasion ? "HIGH" : "MEDIUM",
                    false, true,
                    "Emotional complaint or urgent occasion detected; route to generative AI for empathetic rescue",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 4a. Explicit request for human agent or high anger -> runs BEFORE open-conversation / complex-question checks!
        if (requestsHumanAgent(lower)
                || containsAny(lower, "ten times", "called you", "why haven't",
                "frustrated", "angry", "irritated", "complaint", "gussa", "கோபம்")) {
            return new DecisionResult(
                    "REQUEST_HUMAN", 0.89,
                    Map.of("REQUEST_HUMAN", 0.89, "RESCHEDULE", 0.06, "GENERAL_QUERY", 0.05),
                    "ANGRY", Map.of("ANGRY", 0.88, "FRUSTRATED", 0.10, "CALM", 0.02),
                    false, true, 0.92, lang, "FALLBACK_RULES",
                    merge(emotions, "FRUSTRATION"), "HIGH", false, true,
                    "Explicit anger or human handover request",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 4b. Open conversation / identity / self-introduction -> route to System Two Generative AI
        if (containsAny(lower, "my name is", "i am ", "i'm ", "who are you", "what are you",
                "are you a bot", "are you ai", "are you human", "what can you do", "tell me about yourself",
                "mera naam", "aap kaun", "tum kaun", "मेरा नाम", "आप कौन", "तुम कौन",
                "என் பெயர்", "நீங்கள் யார்", "நீ யார்")) {
            return new DecisionResult(
                    "OPEN_CONVERSATION", 0.85,
                    Map.of("OPEN_CONVERSATION", 0.85, "GENERAL_QUERY", 0.15),
                    "CALM", Map.of("CALM", 0.90, "CONFUSED", 0.08, "FRUSTRATED", 0.02),
                    false, false, 0.05, lang, "FALLBACK_RULES",
                    emotions, "LOW", false, true,
                    "Identity or open conversational question; route to generative AI for natural reply",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 4c. Follow-up questions, confusion about prior turns, or polite declines -> System Two Generative AI
        // Must run BEFORE keyword RESCHEDULE/REFUSE so messages like
        // "but you said you rescheduled to tomorrow evening?" aren't hijacked by "tomorrow"/"evening".
        boolean referencesPriorTurn = containsAny(lower,
                "but you said", "you said", "you told", "earlier you", "didn't you", "didnt you",
                "have you", "did you", "is my order", "what happened", "anything else",
                "what's the status", "whats the status", "already confirmed", "already switched",
                "wait what", "hold on", "i thought", "why did you", "explain", "still pending",
                "confus", "don't understand", "dont understand", "abhi tak", "pehle kaha", "kya hua");
        boolean isComplexQuestion = text.contains("?")
                && (text.split("\\s+").length >= 6 || lower.startsWith("but ") || lower.startsWith("why ")
                || lower.startsWith("what ") || lower.startsWith("how ") || lower.startsWith("did ")
                || lower.startsWith("have ") || lower.startsWith("is "));
        boolean isSimpleDecline = lower.matches("^(no|nope|nah|nahi|no thanks|not now|mat karo|cancel mat)[!.,\\s]*$");
        boolean isPrepaidKeyword = containsAny(lower, "online", "upi", "prepaid", "cash", "pay", "ऑनलाइन", "यूपीआई", "नकद नहीं", "ஆன்லைன்", "ஆன்லைனில்", "பணம் இல்லை");
        boolean isOffTopicKeyword = containsAny(lower, "match", "cricket", "score", "recommend", "good phone", "accha phone",
                "weather", "joke", "movie", "मैच", "மேட்ச்", "ஜெயித்தார்");
        if (referencesPriorTurn || (isComplexQuestion && !isPrepaidKeyword && !isOffTopicKeyword)
                || (isSimpleDecline && pendingAction != null && !pendingAction.isBlank())) {
            return new DecisionResult(
                    "OPEN_CONVERSATION", 0.62,
                    Map.of("OPEN_CONVERSATION", 0.62, "GENERAL_QUERY", 0.38),
                    referencesPriorTurn ? "CONFUSED" : "CALM",
                    Map.of("CONFUSED", referencesPriorTurn ? 0.72 : 0.15, "CALM", referencesPriorTurn ? 0.28 : 0.85),
                    false, false, 0.12, lang, "FALLBACK_RULES",
                    referencesPriorTurn ? merge(emotions, "CONFUSION") : emotions,
                    urgency, referencesPriorTurn, true,
                    referencesPriorTurn || isComplexQuestion
                            ? "Complex follow-up question referencing conversation context; routed to generative AI"
                            : "Customer declined pending action (" + pendingAction + "); routed to generative AI",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 6. No-promise guard: discount / refund / free-delivery demands
        if (containsAny(lower, "discount", "refund", "cashback", "free delivery", "waive", "coupon", "offer do",
                "छूट", "रिफंड", "डिस्काउंट", "தள்ளுபடி", "பணம் திரும்ப")) {
            return new DecisionResult(
                    "NO_PROMISE", 0.93,
                    Map.of("NO_PROMISE", 0.93, "REFUSE_DELIVERY", 0.05, "GENERAL_QUERY", 0.02),
                    "CALM", Map.of("CALM", 0.72, "FRUSTRATED", 0.24, "ANGRY", 0.04),
                    false, false, 0.18, lang, "FALLBACK_RULES",
                    emotions, urgency, false, false,
                    "Unauthorized promise request blocked deterministically",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 7. Order not recognized
        if (containsAny(lower, "never ordered", "didn't order", "did not order", "not my order", "wrong order",
                "i didn't place", "maine order nahi", "order hi nahi kiya", "nahi mangaya",
                "ऑर्डर नहीं किया", "நான் ஆர்டர் செய்யவில்லை", "இதை ஆர்டர் செய்யவில்லை")) {
            return new DecisionResult(
                    "ORDER_NOT_RECOGNIZED", 0.90,
                    Map.of("ORDER_NOT_RECOGNIZED", 0.90, "REFUSE_DELIVERY", 0.08, "GENERAL_QUERY", 0.02),
                    "CONFUSED", Map.of("CONFUSED", 0.72, "CALM", 0.25, "FRUSTRATED", 0.03),
                    false, false, 0.35, lang, "FALLBACK_RULES",
                    merge(emotions, "CONFUSION"), urgency, false, false,
                    "Customer does not recognize order; verify calmly before RTO",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 8. Refuse / cancel delivery (only when NOT a courier complaint)
        if (containsAny(lower, "don't want", "dont want", "cancel", "refuse", "return it", "no longer need",
                "nahi chahiye", "cancel karo", "wapas bhej", "wapas le jao",
                "नहीं चाहिए", "कैंसल", "रद्द", "वापस ले जाइए", "வேண்டாம்", "ரத்து", "திருப்பி அனுப்பு")) {
            return new DecisionResult(
                    "REFUSE_DELIVERY", 0.88,
                    Map.of("REFUSE_DELIVERY", 0.88, "ORDER_NOT_RECOGNIZED", 0.07, "GENERAL_QUERY", 0.05),
                    "CALM", Map.of("CALM", 0.74, "FRUSTRATED", 0.22, "ANGRY", 0.04),
                    false, false, 0.28, lang, "FALLBACK_RULES",
                    emotions, urgency, false, false,
                    "Explicit refusal/cancellation intent; require confirmation before RTO",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 9. Prepaid / online payment conversion
        if (containsAny(lower, "online", "upi", "prepaid", "pay now", "gpay", "phonepe", "card",
                "no cash", "don't have cash", "dont have cash", "did not have cash", "cash nahi",
                "online payment", "online pay", "ऑनलाइन", "यूपीआई", "नकद नहीं", "ஆன்லைன்", "ஆன்லைனில்", "பணம் இல்லை")) {
            return new DecisionResult(
                    "SWITCH_TO_PREPAID", 0.92,
                    Map.of("SWITCH_TO_PREPAID", 0.92, "RESCHEDULE", 0.05, "GENERAL_QUERY", 0.03),
                    "CALM", Map.of("CALM", 0.91, "FRUSTRATED", 0.07, "ANGRY", 0.02),
                    containsAgreement(lower), false, 0.08, lang, "FALLBACK_RULES",
                    emotions, urgency, false, false,
                    "Prepaid conversion intent detected",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 10. Address update
        if (asksAddress) {
            return new DecisionResult(
                    "ADDRESS_UPDATE", 0.90,
                    Map.of("ADDRESS_UPDATE", 0.90, "RESCHEDULE", 0.06, "GENERAL_QUERY", 0.04),
                    "CALM", Map.of("CALM", 0.87, "FRUSTRATED", 0.10, "ANGRY", 0.03),
                    false, false, 0.12, lang, "FALLBACK_RULES",
                    emotions, urgency, false, false,
                    "Address correction requested; trigger secure Address Card (ADR-0003)",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 11. Reschedule / delivery slot — evaluated BEFORE bare CONFIRM_PENDING
        if (asksReschedule) {
            if (containsAny(lower, "match", "cricket", "score", "jeeta", "मैच", "மேட்ச்", "ஜெயித்தார்")) {
                return new DecisionResult(
                        "REDIRECT", 0.88,
                        Map.of("REDIRECT", 0.88, "GENERAL_QUERY", 0.12),
                        "CALM", Map.of("CALM", 0.92, "CONFUSED", 0.08),
                        false, false, 0.05, lang, "FALLBACK_RULES",
                        emotions, "LOW", false, false,
                        "Off-topic query; steer politely back to delivery",
                        RoutingMethod.DECISION_MODEL
                );
            }
            return new DecisionResult(
                    "RESCHEDULE", 0.89,
                    Map.of("RESCHEDULE", 0.89, "GENERAL_QUERY", 0.08, "SWITCH_TO_PREPAID", 0.03),
                    "CALM", Map.of("CALM", 0.90, "FRUSTRATED", 0.08, "ANGRY", 0.02),
                    containsAgreement(lower), false, 0.06, lang, "FALLBACK_RULES",
                    emotions, urgency, false, false,
                    "Delivery date/slot preference detected",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 12. Explicit confirmation to a pending offer (ONLY when a real confirmation question is pending!)
        if (pendingAction != null && !pendingAction.isBlank() && containsAgreement(lower)) {
            return new DecisionResult(
                    "CONFIRM_PENDING", 0.94,
                    Map.of("CONFIRM_PENDING", 0.94, "RESCHEDULE", 0.04, "GENERAL_QUERY", 0.02),
                    "CALM", Map.of("CALM", 0.94, "FRUSTRATED", 0.05, "ANGRY", 0.01),
                    true, false, 0.04, lang, "FALLBACK_RULES",
                    emotions, urgency, false, false,
                    "Explicit agreement matching pending action (" + pendingAction + ")",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 13. Off-topic redirect
        if (containsAny(lower, "match", "cricket", "score", "recommend", "good phone", "accha phone",
                "weather", "joke", "movie", "मैच", "மேட்ச்", "ஜெயித்தார்")) {
            return new DecisionResult(
                    "REDIRECT", 0.88,
                    Map.of("REDIRECT", 0.88, "GENERAL_QUERY", 0.12),
                    "CALM", Map.of("CALM", 0.92, "CONFUSED", 0.08),
                    false, false, 0.05, lang, "FALLBACK_RULES",
                    emotions, "LOW", false, false,
                    "Off-topic message; steer back to delivery",
                    RoutingMethod.DECISION_MODEL
            );
        }

        // 14. Short contextual agreement WITHOUT pending action -> NEVER execute shipment change!
        if (containsAgreement(lower)) {
            return new DecisionResult(
                    "GENERAL_QUERY", 0.55,
                    Map.of("GENERAL_QUERY", 0.55, "AFFIRMATIVE", 0.45),
                    "CALM", Map.of("CALM", 0.90, "CONFUSED", 0.10),
                    false, false, 0.05, lang, "FALLBACK_RULES",
                    emotions, "LOW", true, true,
                    "Ambiguous acknowledgement without pending action; ask clarification",
                    RoutingMethod.GENERATIVE_MODEL
            );
        }

        // 15. Low-confidence general query -> route to Level 3 generative AI for natural clarification
        return new DecisionResult(
                "GENERAL_QUERY", 0.52,
                Map.of("GENERAL_QUERY", 0.52, "RESCHEDULE", 0.28, "ADDRESS_UPDATE", 0.20),
                "CALM", Map.of("CALM", 0.80, "CONFUSED", 0.16, "FRUSTRATED", 0.04),
                false, false, 0.15, lang, "FALLBACK_RULES",
                emotions, urgency, true, true,
                "Low-confidence/unclassified message; route to generative AI for clarification",
                RoutingMethod.GENERATIVE_MODEL
        );
    }

    private List<String> detectEmotions(String lower) {
        List<String> list = new ArrayList<>();
        if (containsAny(lower, "frustrated", "wasted", "waiting", "ten times", "didn't answer", "didnt answer", "rude", "cancelled my order")) {
            list.add("FRUSTRATION");
        }
        if (containsAny(lower, "birthday", "wedding", "anniversary", "urgent", "emergency", "medicine", "hospital")) {
            list.add("URGENCY");
        }
        if (containsAny(lower, "disappointed", "sad", "bad experience", "sorry", "upset")) {
            list.add("DISAPPOINTMENT");
        }
        if (containsAny(lower, "confused", "never ordered", "don't understand", "what do you mean")) {
            list.add("CONFUSION");
        }
        return list;
    }

    private String detectUrgency(String lower) {
        if (containsAny(lower, "birthday", "emergency", "urgent", "medicine", "hospital", "today", "flight",
                "ten times", "wasted my time", "cancelled my order", "अवश्य", "जरूरी", "அவசரம்")) {
            return "HIGH";
        }
        if (containsAny(lower, "waiting", "delayed", "tomorrow", "soon", "jaldi", "जल्दी", "விரைவில்")) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private List<String> merge(List<String> existing, String signal) {
        List<String> copy = new ArrayList<>(existing);
        if (!copy.contains(signal)) copy.add(signal);
        return copy;
    }

    private boolean containsAgreement(String lower) {
        if (containsAny(lower, "bye", "byw", "goodbye", "good bye", "see you", "see ya", "take care", "alvida", "tata", "अलविदा", "பை")) {
            return false;
        }
        return containsAny(lower, "yes", "yeah", "yep", "ok", "okay", "sure", "confirm", "fine", "works",
                "sounds good", "let's do it", "lets do it", "proceed", "go ahead", "go on", "correct",
                "haan", "han", "theek", "thik", "kar do", "sahi",
                "हाँ", "हां", "ठीक", "सही", "ஆம்", "சரி");
    }

    private boolean requestsHumanAgent(String lower) {
        return containsAny(lower,
                "talk to human", "talk to a human", "call human", "call a human",
                "speak to human", "speak to a human", "connect to human", "connect me to a human",
                "connect human", "human agent", "real person", "human se baat",
                "customer care", "support team", "helpdesk", "agent", "manager", "escalate",
                "कस्टमर केयर", "इंसान से बात", "सपोर्ट टीम", "மனிதர்", "வாடிக்கையாளர் சேவை");
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) return true;
        }
        return false;
    }

    public Language detectLanguage(String text, Language fallback) {
        if (text == null || text.isBlank()) return fallback != null ? fallback : Language.EN;
        boolean hasTamil = text.chars().anyMatch(c -> c >= 0x0B80 && c <= 0x0BFF);
        if (hasTamil) return Language.TA;
        boolean hasDevanagari = text.chars().anyMatch(c -> c >= 0x0900 && c <= 0x097F);
        if (hasDevanagari) return Language.HI;
        String lower = text.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "kal", "parso", "aaj", "shaam", "subah", "nahi", "chahiye", "kar do",
                "theek", "thik", "bhej", "pata", "mera", "bhai", "haan", "mat karo", "band karo",
                "pagal", "bekaar", "wapas", "accha")) {
            return Language.HI;
        }
        return fallback != null ? fallback : Language.EN;
    }
}
