package com.dellivery.agent;

import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;

/**
 * Deterministic multilingual System One fallback classifier (EN / HI / Hinglish / TA).
 * Guarantees safe routing even when Gemini Decision 2 Preview is unavailable or unconfigured.
 */
@Service
public class FallbackDecisionService {

    public DecisionResult classify(String sanitizedMessage, Language currentLanguage, NdrReason ndrReason, String pendingAction) {
        String text = sanitizedMessage == null ? "" : sanitizedMessage.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        Language lang = detectLanguage(text, currentLanguage);

        // 1. Abusive detection -> polite close, zero TMS writes
        if (containsAny(lower, "idiot", "stupid", "scam", "fraud", "chor", "bakwas", "worst", "nonsense",
                "rubbish", "useless", "cheat", "go to hell", "pagal", "bekaar", "bekar", "dimaag mat",
                "मुर्ख", "धोखा", "बेकार", "परेशान मत करो", "ஏமாற்று", "பயனற்றவர்கள்", "தொல்லை")) {
            return new DecisionResult(
                    "COMPLAINT_ABUSIVE", 0.91,
                    Map.of("COMPLAINT_ABUSIVE", 0.91, "GENERAL_QUERY", 0.09),
                    "ABUSIVE", Map.of("ABUSIVE", 0.93, "ANGRY", 0.06, "CALM", 0.01),
                    false, true, 0.96, lang, "FALLBACK_RULES"
            );
        }

        // 2. Angry / escalation detection
        if (containsAny(lower, "ten times", "called you", "why haven't", "talk to human", "agent", "manager",
                "frustrated", "angry", "irritated", "complaint", "escalate", "gussa", "human se baat",
                "कस्टमर केयर", "इंसान से बात", "மனிதர்", "கோபம்")) {
            return new DecisionResult(
                    "REQUEST_HUMAN", 0.89,
                    Map.of("REQUEST_HUMAN", 0.89, "RESCHEDULE", 0.06, "GENERAL_QUERY", 0.05),
                    "ANGRY", Map.of("ANGRY", 0.88, "FRUSTRATED", 0.10, "CALM", 0.02),
                    false, true, 0.92, lang, "FALLBACK_RULES"
            );
        }

        // 3. No-promise guard: discount / refund / free-delivery demands
        if (containsAny(lower, "discount", "refund", "cashback", "free delivery", "waive", "coupon", "offer do",
                "छूट", "रिफंड", "डिस्काउंट", "தள்ளுபடி", "பணம் திரும்ப")) {
            return new DecisionResult(
                    "NO_PROMISE", 0.93,
                    Map.of("NO_PROMISE", 0.93, "REFUSE_DELIVERY", 0.05, "GENERAL_QUERY", 0.02),
                    "CALM", Map.of("CALM", 0.72, "FRUSTRATED", 0.24, "ANGRY", 0.04),
                    false, false, 0.18, lang, "FALLBACK_RULES"
            );
        }

        // 4. Order not recognized
        if (containsAny(lower, "never ordered", "didn't order", "did not order", "not my order", "wrong order",
                "i didn't place", "maine order nahi", "order hi nahi kiya", "nahi mangaya",
                "ऑर्डर नहीं किया", "நான் ஆர்டர் செய்யவில்லை", "இதை ஆர்டர் செய்யவில்லை")) {
            return new DecisionResult(
                    "ORDER_NOT_RECOGNIZED", 0.90,
                    Map.of("ORDER_NOT_RECOGNIZED", 0.90, "REFUSE_DELIVERY", 0.08, "GENERAL_QUERY", 0.02),
                    "CONFUSED", Map.of("CONFUSED", 0.72, "CALM", 0.25, "FRUSTRATED", 0.03),
                    false, false, 0.35, lang, "FALLBACK_RULES"
            );
        }

        // 5. Refuse / cancel delivery
        if (containsAny(lower, "don't want", "dont want", "cancel", "refuse", "return it", "no longer need",
                "nahi chahiye", "cancel karo", "wapas bhej", "wapas le jao",
                "नहीं चाहिए", "कैंसल", "रद्द", "वापस ले जाइए", "வேண்டாம்", "ரத்து", "திருப்பி அனுப்பு")) {
            return new DecisionResult(
                    "REFUSE_DELIVERY", 0.88,
                    Map.of("REFUSE_DELIVERY", 0.88, "ORDER_NOT_RECOGNIZED", 0.07, "GENERAL_QUERY", 0.05),
                    "CALM", Map.of("CALM", 0.74, "FRUSTRATED", 0.22, "ANGRY", 0.04),
                    false, false, 0.28, lang, "FALLBACK_RULES"
            );
        }

        // 6. Prepaid / online payment conversion
        if (containsAny(lower, "online", "upi", "prepaid", "pay now", "gpay", "phonepe", "card",
                "no cash", "don't have cash", "dont have cash", "did not have cash", "cash nahi",
                "online payment", "online pay", "ऑनलाइन", "यूपीआई", "नकद नहीं", "ஆன்லைன்", "ஆன்லைனில்", "பணம் இல்லை")) {
            return new DecisionResult(
                    "SWITCH_TO_PREPAID", 0.92,
                    Map.of("SWITCH_TO_PREPAID", 0.92, "RESCHEDULE", 0.05, "GENERAL_QUERY", 0.03),
                    "CALM", Map.of("CALM", 0.91, "FRUSTRATED", 0.07, "ANGRY", 0.02),
                    containsAgreement(lower), false, 0.08, lang, "FALLBACK_RULES"
            );
        }

        // 7. Address update
        if (containsAny(lower, "[address]", "[pincode]", "address", "wrong address", "change address",
                "update address", "pata", "galat pata", "location", "landmark", "pincode", "flat ",
                "पता", "एड्रेस", "முகவரி")) {
            return new DecisionResult(
                    "ADDRESS_UPDATE", 0.90,
                    Map.of("ADDRESS_UPDATE", 0.90, "RESCHEDULE", 0.06, "GENERAL_QUERY", 0.04),
                    "CALM", Map.of("CALM", 0.87, "FRUSTRATED", 0.10, "ANGRY", 0.03),
                    false, false, 0.12, lang, "FALLBACK_RULES"
            );
        }

        // 8. Reschedule / delivery slot — evaluated BEFORE bare CONFIRM_PENDING so
        // messages with both agreement + a specific date/slot (e.g. "parso subah theek hai")
        // always parse the requested slot instead of blindly confirming the default offer.
        if (containsAny(lower, "tomorrow", "day after", "today", "evening", "morning", "afternoon", "reschedule",
                "next day", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
                "kal", "parso", "aaj", "shaam", "subah", "dopahar", "bhej do", "deliver",
                "कल", "परसों", "आज", "शाम", "सुबह", "दोपहर", "நாளை", "மாலை", "காலை", "மதியம்")) {
            // Catch off-topic "aaj match kaun jeeta" or "today cricket score" before reschedule!
            if (containsAny(lower, "match", "cricket", "score", "jeeta", "मैच", "மேட்ச்", "ஜெயித்தார்")) {
                return new DecisionResult(
                        "REDIRECT", 0.88,
                        Map.of("REDIRECT", 0.88, "GENERAL_QUERY", 0.12),
                        "CALM", Map.of("CALM", 0.92, "CONFUSED", 0.08),
                        false, false, 0.05, lang, "FALLBACK_RULES"
                );
            }
            return new DecisionResult(
                    "RESCHEDULE", 0.89,
                    Map.of("RESCHEDULE", 0.89, "GENERAL_QUERY", 0.08, "SWITCH_TO_PREPAID", 0.03),
                    "CALM", Map.of("CALM", 0.90, "FRUSTRATED", 0.08, "ANGRY", 0.02),
                    containsAgreement(lower), false, 0.06, lang, "FALLBACK_RULES"
            );
        }

        // 9. Explicit confirmation to a pending offer (1-turn confirm rule)
        if (pendingAction != null && !pendingAction.isBlank() && containsAgreement(lower)) {
            return new DecisionResult(
                    "CONFIRM_PENDING", 0.94,
                    Map.of("CONFIRM_PENDING", 0.94, "RESCHEDULE", 0.04, "GENERAL_QUERY", 0.02),
                    "CALM", Map.of("CALM", 0.94, "FRUSTRATED", 0.05, "ANGRY", 0.01),
                    true, false, 0.04, lang, "FALLBACK_RULES"
            );
        }

        // 10. Off-topic redirect
        if (containsAny(lower, "match", "cricket", "score", "recommend", "good phone", "accha phone",
                "weather", "joke", "movie", "मैच", "மேட்ச்", "ஜெயித்தார்")) {
            return new DecisionResult(
                    "REDIRECT", 0.88,
                    Map.of("REDIRECT", 0.88, "GENERAL_QUERY", 0.12),
                    "CALM", Map.of("CALM", 0.92, "CONFUSED", 0.08),
                    false, false, 0.05, lang, "FALLBACK_RULES"
            );
        }

        // 11. General affirmative or query
        if (containsAgreement(lower)) {
            return new DecisionResult(
                    "AFFIRMATIVE", 0.80,
                    Map.of("AFFIRMATIVE", 0.80, "RESCHEDULE", 0.15, "GENERAL_QUERY", 0.05),
                    "CALM", Map.of("CALM", 0.92, "FRUSTRATED", 0.06, "ANGRY", 0.02),
                    true, false, 0.05, lang, "FALLBACK_RULES"
            );
        }

        return new DecisionResult(
                "GENERAL_QUERY", 0.62,
                Map.of("GENERAL_QUERY", 0.62, "RESCHEDULE", 0.22, "ADDRESS_UPDATE", 0.16),
                "CALM", Map.of("CALM", 0.82, "CONFUSED", 0.14, "FRUSTRATED", 0.04),
                false, false, 0.15, lang, "FALLBACK_RULES"
        );
    }

    private boolean containsAgreement(String lower) {
        return containsAny(lower, "yes", "yeah", "yep", "ok", "okay", "sure", "confirm", "fine", "works",
                "proceed", "go ahead", "correct", "haan", "han", "theek", "thik", "kar do", "sahi",
                "हाँ", "हां", "ठीक", "सही", "ஆம்", "சரி");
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
            return Language.HINGLISH;
        }
        return fallback != null ? fallback : Language.EN;
    }
}
