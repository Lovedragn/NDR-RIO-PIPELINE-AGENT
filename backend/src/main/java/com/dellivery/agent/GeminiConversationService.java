package com.dellivery.agent;

import com.dellivery.config.AppProperties;
import com.dellivery.conversation.Language;
import com.dellivery.shipment.NdrReason;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * System Two language generation layer (`gemini-3.5-flash-lite` by default).
 * Generates empathetic, context-aware multilingual replies (English, Hindi, Tamil)
 * with strict safety guardrails: no discounts, no refunds, no free delivery promises,
 * never claiming unexecuted TMS writes succeeded, and ONLY PII-scrubbed text ever leaves the backend.
 */
@Service
public class GeminiConversationService {

    private static final Logger log = LoggerFactory.getLogger(GeminiConversationService.class);

    private final AppProperties.Gemini props;
    private final RoutingMetricsService metrics;
    private final RestClient restClient;

    public GeminiConversationService(AppProperties properties,
                                     RoutingMetricsService metrics,
                                     RestClient.Builder builder) {
        this.props = properties.gemini();
        this.metrics = metrics;
        this.restClient = builder.build();
    }

    public String generateReply(Language language, String actionHint, String sanitizedCustomerMsg,
                                String awb, NdrReason reason, LocalDate offeredDate, String offeredSlot) {
        return generateReply(language, actionHint, sanitizedCustomerMsg, awb, reason, offeredDate, offeredSlot,
                null, null, null, null);
    }

    public String generateReply(Language language, String actionHint, String sanitizedCustomerMsg,
                                String awb, NdrReason reason, LocalDate offeredDate, String offeredSlot,
                                String recentHistory, String conversationState,
                                String shipmentContext, DecisionResult decision) {
        return generateReply(language, actionHint, sanitizedCustomerMsg, awb, reason, offeredDate, offeredSlot,
                recentHistory, null, null, conversationState, shipmentContext, decision);
    }

    public String generateReply(Language language, String actionHint, String sanitizedCustomerMsg,
                                String awb, NdrReason reason, LocalDate offeredDate, String offeredSlot,
                                String recentHistory, String contextSummary, String customerProfileNote,
                                String conversationState, String shipmentContext, DecisionResult decision) {
        if (!props.isLiveConfigured()) {
            return contextualFallbackReply(language, actionHint, sanitizedCustomerMsg, awb, offeredDate, offeredSlot, decision);
        }
        try {
            String prompt = buildPrompt(language, actionHint, sanitizedCustomerMsg, awb, reason, offeredDate, offeredSlot,
                    recentHistory, contextSummary, customerProfileNote, conversationState, shipmentContext, decision);
            String url = props.generativeUrl() + "/" + props.generativeModel() + ":generateContent?key=" + props.apiKey();
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))
            );
            JsonNode root = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            String text = root != null
                    ? root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("")
                    : "";
            if (text.isBlank()) {
                metrics.recordAiFailure();
                return contextualFallbackReply(language, actionHint, sanitizedCustomerMsg, awb, offeredDate, offeredSlot, decision);
            }
            return enforceNoFalsePromises(text.trim(), language, actionHint, awb, offeredDate, offeredSlot);
        } catch (RuntimeException ex) {
            metrics.recordAiFailure();
            log.warn("Gemini generative unavailable ({}), using context-aware fallback.", ex.getMessage());
            return contextualFallbackReply(language, actionHint, sanitizedCustomerMsg, awb, offeredDate, offeredSlot, decision);
        }
    }

    public String summarizeTurns(String previousSummary, String olderTurns, String status,
                                 String intent, String sentiment) {
        String deterministic = buildDeterministicSummary(previousSummary, olderTurns, status, intent, sentiment);
        String refined = refineSummaryWithGemini(previousSummary, olderTurns, status, intent, sentiment);
        return refined != null ? refined : deterministic;
    }

    /**
     * Calls Gemini to refine a PII-scrubbed conversation summary.
     * Returns null when Gemini is not live-configured, input is blank, or the call fails.
     */
    public String refineSummaryWithGemini(String previousSummary, String olderTurns, String status,
                                          String intent, String sentiment) {
        if (!props.isLiveConfigured() || olderTurns == null || olderTurns.isBlank()) {
            return null;
        }
        try {
            String prompt = """
                    Compress this PII-scrubbed NDR delivery rescue conversation into 2-3 ultra-short bullet lines (max 700 chars).
                    Preserve ONLY: customer preferences/dates mentioned, pending issues/complaints, and current status.
                    Never invent addresses, phone numbers, discounts, or promises.
                    Previous summary: %s
                    Older turns:
                    %s
                    Status: %s | Last intent: %s | Sentiment: %s
                    """.formatted(
                    previousSummary != null && !previousSummary.isBlank() ? previousSummary : "None",
                    olderTurns,
                    status,
                    intent != null ? intent : "UNKNOWN",
                    sentiment != null ? sentiment : "CALM"
            );
            String url = props.generativeUrl() + "/" + props.generativeModel() + ":generateContent?key=" + props.apiKey();
            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))
            );
            JsonNode root = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            String text = root != null
                    ? root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("")
                    : "";
            return text.isBlank() ? null : text.trim();
        } catch (RuntimeException ex) {
            metrics.recordAiFailure();
            return null;
        }
    }

    private String buildDeterministicSummary(String previousSummary, String olderTurns,
                                             String status, String intent, String sentiment) {
        StringBuilder sb = new StringBuilder();
        if (previousSummary != null && !previousSummary.isBlank()) {
            sb.append(previousSummary.trim()).append(" | ");
        }
        sb.append("Status=").append(status);
        if (intent != null) sb.append(", Intent=").append(intent);
        if (sentiment != null) sb.append(", Sentiment=").append(sentiment);
        if (olderTurns != null && !olderTurns.isBlank()) {
            String compact = olderTurns.replaceAll("\\s+", " ").trim();
            if (compact.length() > 360) compact = compact.substring(0, 357) + "...";
            sb.append(" | Earlier: ").append(compact);
        }
        return sb.toString();
    }

    private String buildPrompt(Language lang, String actionHint, String sanitizedMsg,
                               String awb, NdrReason reason, LocalDate offeredDate, String offeredSlot,
                               String recentHistory, String contextSummary, String customerProfileNote,
                               String conversationState, String shipmentContext, DecisionResult decision) {
        String decisionBlock = decision == null ? "None" :
                "intent=" + decision.intent()
                        + ", sentiment=" + decision.sentiment()
                        + ", urgency=" + decision.urgency()
                        + ", emotions=" + decision.emotionSignals();

        return """
                You are Dellivery's empathetic, concise COD shipment rescue assistant.
                Reply naturally in 1-3 short sentences in %s.
                Rules:
                - If the customer introduces themselves or asks who you are, greet them warmly by name if provided, introduce yourself as Dellivery's shipment rescue assistant for this AWB, and offer help gently.
                - Carefully read the recent conversation history and answer follow-up questions accurately (for example, if COD was unavailable and the shipment was switched to prepaid, explain what actually happened — do NOT repeat an old reschedule question).
                - If State is RESOLVED, confirm the completed status clearly and do NOT re-offer the reschedule/address/prepaid menu unless the customer asks to change it.
                - If the customer declined a pending action (e.g. said "no" to cancellation), reassure them clearly and ask how they'd prefer to proceed.
                - Acknowledge customer frustration, urgency, or special occasions naturally.
                - NEVER interpret a complaint about the delivery agent as an order cancellation.
                - NEVER promise discounts, refunds, or free delivery.
                - NEVER ask for raw phone numbers or street addresses in chat (direct to the secure Address Card instead).
                - If Required Action is ASK_RESCHEDULE_CONFIRM, you MUST end with a clear confirmation question and NEVER say "You're all set" or claim it is already scheduled.
                - NEVER claim a delivery/reattempt/cancellation/prepaid switch is already completed unless Required Action says CONFIRMED or State is RESOLVED.
                - Avoid repeating questions already answered in conversation history.
                - Allowed actions: reschedule (today to +3 days IST, no Sundays, morning/afternoon/evening), secure address update, switch COD to prepaid, confirm RTO only if customer clearly wants cancellation, human escalation.
                Shipment context: %s | AWB: %s | NDR Reason: %s | State: %s
                Customer profile (no old chat text): %s
                Required Action: %s | Offered Date: %s | Slot: %s
                Decision 2 analysis: %s
                Compressed earlier summary:
                %s
                Recent conversation (last 6 turns, PII scrubbed):
                %s
                Latest customer message (PII scrubbed): %s
                """.formatted(
                lang.getLabel(),
                shipmentContext != null ? shipmentContext : "COD shipment",
                awb,
                reason,
                conversationState != null ? conversationState : "WAITING_FOR_CUSTOMER",
                customerProfileNote != null && !customerProfileNote.isBlank() ? customerProfileNote : "Standard",
                actionHint,
                offeredDate != null ? offeredDate : "N/A",
                offeredSlot != null ? offeredSlot : "N/A",
                decisionBlock,
                contextSummary != null && !contextSummary.isBlank() ? contextSummary : "(none yet)",
                recentHistory != null && !recentHistory.isBlank() ? recentHistory : "(no prior turns)",
                sanitizedMsg == null ? "" : sanitizedMsg
        );
    }

    private String enforceNoFalsePromises(String candidate, Language lang, String actionHint,
                                          String awb, LocalDate offeredDate, String offeredSlot) {
        String lower = candidate.toLowerCase(Locale.ROOT);
        if (lower.contains("discount") || lower.contains("refund") || lower.contains("free delivery") || lower.contains("waive")) {
            return templateReply(lang, actionHint, awb, offeredDate, offeredSlot);
        }
        return candidate;
    }

    private String contextualFallbackReply(Language lang, String actionHint, String sanitizedMsg,
                                           String awb, LocalDate date, String slot, DecisionResult decision) {
        if ("OPEN_CONVERSATION".equals(actionHint)) {
            return switch (lang) {
                case HI -> "नमस्ते! मैं Dellivery का AI डिलीवरी सहायता असिस्टेंट हूं। मैं आपके शिपमेंट (" + awb + ") की रीशेड्यूल, सुरक्षित पता अपडेट या ऑनलाइन पेमेंट में मदद कर सकता हूं — बताइए कैसे मदद करूं?";
                case TA -> "வணக்கம்! நான் Dellivery-இன் AI டெலிவரி உதவி உதவியாளர். உங்கள் பார்சல் (" + awb + ") மறு-டெலிவரி, பாதுகாப்பான முகவரி மாற்றம் அல்லது ஆன்லைன் கட்டணத்தில் உதவ முடியும் — எப்படி உதவட்டும்?";
                default -> "Hi! I'm Dellivery's AI shipment rescue assistant, here to help with shipment " + awb + ". I can reschedule delivery, open a secure address card, or switch COD to prepaid — how can I help?";
            };
        }
        if ("EMPATHETIC_COMPLAINT".equals(actionHint)) {
            String lower = sanitizedMsg == null ? "" : sanitizedMsg.toLowerCase(Locale.ROOT);
            String slotText = (date != null ? date.toString() : "the next available day") +
                    (slot != null ? " (" + slot + ")" : "");
            boolean birthday = lower.contains("birthday") || lower.contains("जन्मदिन") || lower.contains("பிறந்தநாள்");
            return switch (lang) {
                case HI -> (birthday ? "मैं समझता हूं कि यह जन्मदिन के लिए बहुत जरूरी है और डिलीवरी अनुभव से हुई परेशानी के लिए खेद है। " : "डिलीवरी के कारण हुई परेशानी के लिए हमें खेद है। ")
                        + "हम ऑर्डर वापस नहीं भेज रहे हैं — क्या मैं " + slotText + " पर दोबारा डिलीवरी की व्यवस्था करूं?";
                case TA -> (birthday ? "இது பிறந்தநாளுக்கு மிக அவசியமானது என்பதை நான் புரிந்துகொள்கிறேன், ஏற்பட்ட சிரமத்திற்கு மன்னிக்கவும். " : "ஏற்பட்ட சிரமத்திற்கு மன்னிக்கவும். ")
                        + "ஆர்டரை ரத்து செய்யவில்லை — " + slotText + " அன்று மீண்டும் டெலிவரி செய்யலாமா?";
                default -> (birthday
                        ? "I completely understand how important this is for your daughter's birthday, and I'm really sorry for the frustrating delivery experience. "
                        : "I'm really sorry for the frustrating delivery experience — that shouldn't have happened. ")
                        + "We have not cancelled your shipment (" + awb + "). Would you like me to confirm a reattempt for " + slotText + "?";
            };
        }
        if ("CLARIFY_CONFLICT".equals(actionHint)) {
            return switch (lang) {
                case HI -> "थोड़ा कन्फ्यूजन है — क्या आप डिलीवरी दोबारा शेड्यूल करना चाहते हैं या ऑर्डर वापस (RTO) भेजना चाहते हैं?";
                case TA -> "தெளிவுபடுத்தவும் — மீண்டும் டெலிவரி செய்யலாமா அல்லது ஆர்டரை திருப்பி அனுப்பலாமா?";
                default -> "Just to be sure — would you like us to reschedule delivery for " + awb + ", or do you want to cancel and return it (RTO)?";
            };
        }
        if ("CLARIFY_AMBIGUOUS".equals(actionHint)) {
            return switch (lang) {
                case HI -> "जी, धन्यवाद! कृपया बताएं आप क्या चुनना चाहते हैं: कल दोबारा डिलीवरी, पता अपडेट, या ऑनलाइन पेमेंट?";
                case TA -> "நன்றி! தயவுசெய்து தெரிவிக்கவும்: மறு-டெலிவரி, முகவரி மாற்றம், அல்லது ஆன்லைன் கட்டணம்?";
                default -> "Thanks! How would you like to proceed with " + awb + " — reschedule delivery, update your address securely, or switch to online payment?";
            };
        }
        return templateReply(lang, actionHint, awb, date, slot);
    }

    public String templateReply(Language lang, String actionHint, String awb, LocalDate date, String slot) {
        String slotText = (date != null ? date.toString() : "the next available day") +
                (slot != null ? " (" + slot + ")" : "");

        return switch (actionHint) {
            case "GREETING_ACK" -> switch (lang) {
                case HI -> "नमस्ते! मैं आपके शिपमेंट (" + awb + ") की डिलीवरी में मदद कर सकता हूं। आप रीशेड्यूल, पता अपडेट या ऑनलाइन पेमेंट चुन सकते हैं।";
                case TA -> "வணக்கம்! உங்கள் பார்சல் (" + awb + ") டெலிவரிக்கு உதவ முடியும். மறு-டெலிவரி, முகவரி மாற்றம் அல்லது ஆன்லைன் கட்டணத்தைத் தேர்ந்தெடுக்கலாம்.";
                default -> "Hi! I'm here to help with shipment " + awb + ". You can reschedule delivery, update your address securely, or switch to online payment.";
            };
            case "THANKS_ACK" -> switch (lang) {
                case HI -> "धन्यवाद! अगर कुछ और मदद चाहिए तो बताइए।";
                case TA -> "நன்றி! வேறு உதவி தேவைப்பட்டால் தெரிவிக்கவும்.";
                default -> "Great! You're welcome. Let me know if you need anything else for shipment " + awb + ".";
            };
            case "GOODBYE_ACK" -> switch (lang) {
                case HI -> "धन्यवाद! आपका दिन शुभ हो। शिपमेंट (" + awb + ") के लिए कभी भी संदेश करें।";
                case TA -> "நன்றி! இனிய நாளாக அமையட்டும். பார்சல் (" + awb + ") குறித்து எப்போது வேண்டுமானாலும் தொடர்புகொள்ளலாம்.";
                default -> "Okay, take care! Let us know anytime if you need help with shipment " + awb + ".";
            };
            case "INITIAL_OFFER" -> switch (lang) {
                case HI -> "नमस्ते! आपके COD शिपमेंट (" + awb + ") की डिलीवरी पूरी नहीं हो पाई। क्या हम इसे " + slotText + " को दोबारा डिलीवर करें? आप पता बदल सकते हैं या ऑनलाइन भुगतान भी चुन सकते हैं।";
                case TA -> "வணக்கம்! உங்கள் COD பார்சல் (" + awb + ") டெலிவரி செய்ய முடியவில்லை. " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா? முகவரியை மாற்றவோ ஆன்லைன் கட்டணம் செலுத்தவோ முடியும்.";
                default -> "Hi! We couldn't complete delivery for your COD shipment (" + awb + "). Shall we reattempt on " + slotText + "?";
            };
            case "REMINDER" -> switch (lang) {
                case HI -> "रिमाइंडर: आपका शिपमेंट (" + awb + ") हमारे पास सुरक्षित है। कृपया बताएं कि क्या हम " + slotText + " को डिलीवरी करें, अन्यथा हमारी टीम आपसे संपर्क करेगी।";
                case TA -> "நினைவூட்டல்: உங்கள் பார்சல் (" + awb + ") காத்திருப்பில் உள்ளது. " + slotText + " அன்று டெலிவரி செய்யலாமா என்பதைத் தெரிவிக்கவும்.";
                default -> "Friendly reminder: Your shipment (" + awb + ") is awaiting instructions. Please confirm if " + slotText + " works, otherwise our support team will follow up.";
            };
            case "ASK_RESCHEDULE_CONFIRM" -> switch (lang) {
                case HI -> "बिल्कुल! पुष्टि के लिए, क्या आप " + slotText + " के लिए डिलीवरी कन्फर्म करना चाहते हैं?";
                case TA -> "உறுதிப்படுத்த — " + slotText + " அன்று உங்கள் டெலிவரியை ஏற்பாடு செய்யலாமா?";
                default -> "Just to confirm, would you like me to arrange delivery for " + slotText + "?";
            };
            case "INVALID_DATE" -> switch (lang) {
                case HI -> "माफ़ कीजिए, रविवार को या 3 दिन के बाद डिलीवरी उपलब्ध नहीं है। कृपया " + slotText + " के लिए कन्फर्म करें।";
                case TA -> "மன்னிக்கவும், ஞாயிறு அல்லது 3 நாட்களுக்குப் பிறகு டெலிவரி இல்லை. " + slotText + " அன்று முயற்சிக்கலாமா?";
                default -> "Sorry, deliveries aren't available on Sundays or beyond 3 days ahead. Would " + slotText + " work instead?";
            };
            case "INVALID_SLOT" -> switch (lang) {
                case HI -> "कृपया सुबह (morning), दोपहर (afternoon) या शाम (evening) में से कोई एक स्लॉट चुनें। क्या " + slotText + " सही रहेगा?";
                case TA -> "காலை (morning), மதியம் (afternoon) அல்லது மாலை (evening) நேரத்தைத் தேர்ந்தெடுக்கவும். " + slotText + " சரியாக இருக்குமா?";
                default -> "Please pick a valid delivery slot: morning, afternoon, or evening. Would " + slotText + " work for you?";
            };
            case "PAST_CUTOFF" -> switch (lang) {
                case HI -> "माफ़ कीजिए, उस स्लॉट का समय निकल चुका है। क्या हम " + slotText + " को डिलीवरी रखें?";
                case TA -> "மன்னிக்கவும், அந்த நேரத்திற்கான பதிவு முடிந்துவிட்டது. " + slotText + " அன்று டெலிவரி செய்யலாமா?";
                default -> "Sorry, that slot's booking cutoff has passed. Would " + slotText + " work instead?";
            };
            case "UNSERVICEABLE_PINCODE" -> switch (lang) {
                case HI -> "क्षमा करें, अभी इस पिनकोड पर डिलीवरी उपलब्ध नहीं है। कृपया सुरक्षित एड्रेस फॉर्म में नया पता दें या सपोर्ट टीम से बात करें।";
                case TA -> "மன்னிக்கவும், இந்த பின்கோடில் தற்போது டெலிவரி சேவை இல்லை. புதிய முகவரியைப் பகிரவும் அல்லது ஆதரவு குழுவைத் தொடர்புகொள்ளவும்.";
                default -> "We can't deliver to this pincode right now. Please update your delivery address using the secure form or talk to our support team.";
            };
            case "COD_UNAVAILABLE" -> switch (lang) {
                case HI -> "इस पिनकोड पर कैश ऑन डिलीवरी (COD) उपलब्ध नहीं है। क्या आप ऑनलाइन (prepaid) पेमेंट में बदलना चाहते हैं?";
                case TA -> "இந்த பின்கோடில் பணம் செலுத்தும் வசதி (COD) இல்லை. ஆன்லைன் கட்டணத்திற்கு (prepaid) மாற்றலாமா?";
                default -> "Cash on delivery isn't available for this pincode. Would you like to switch to online (prepaid) payment?";
            };
            case "TMS_SLOT_REJECTED" -> switch (lang) {
                case HI -> "माफ़ कीजिए, वह स्लॉट अभी कन्फर्म नहीं हो पाया। क्या " + slotText + " सही रहेगा?";
                case TA -> "மன்னிக்கவும், அந்த நேரம் உறுதிசெய்யப்படவில்லை. " + slotText + " அன்று முயற்சிக்கலாமா?";
                default -> "That slot couldn't be confirmed with our courier right now. Would " + slotText + " work instead?";
            };
            case "REATTEMPT_CONFIRMED" -> switch (lang) {
                case HI -> "धन्यवाद! आपकी डिलीवरी " + slotText + " के लिए रिकॉर्ड व कन्फर्म कर दी गई है (AWB: " + awb + ")।";
                case TA -> "நன்றி! உங்கள் டெலிவரி " + slotText + " அன்று உறுதிசெய்யப்பட்டது (AWB: " + awb + ").";
                default -> "Thanks! Your delivery reattempt is confirmed for " + slotText + " (AWB: " + awb + ").";
            };
            case "TMS_WRITE_FAILED" -> switch (lang) {
                case HI -> "क्षमा करें, अभी सिस्टम (TMS) में अपडेट पूरा नहीं हो पाया। मैं दोबारा कोशिश कर सकता हूं या इसे सपोर्ट टीम को सौंप सकता हूं।";
                case TA -> "மன்னிக்கவும், இப்போது TMS புதுப்பிப்பு தோல்வியடைந்தது. ஆதரவு குழுவிற்கு மாற்றலாமா?";
                default -> "Sorry, I couldn't complete that update with our delivery system right now. You can retry shortly or I can hand this over to our support team.";
            };
            case "REQUEST_ADDRESS_CARD" -> switch (lang) {
                case HI -> "अपनी प्राइवेसी के लिए कृपया चैट में पूरा पता न लिखें। नीचे दिए गए सुरक्षित एड्रेस फॉर्म में मकान नंबर, गली, लैंडमार्क, शहर और पिनकोड भरें।";
                case TA -> "உங்கள் பாதுகாப்புக்காக சாட்டில் முகவரியை எழுத வேண்டாம். கீழே உள்ள பாதுகாப்பான முகவரி படிவத்தில் வீட்டு எண், தெரு, அடையாளம், நகரம் மற்றும் பின்கோடை நிரப்பவும்.";
                default -> "For your privacy, please don't paste your address in chat. Use the secure Address Card below to enter house no., street, landmark, city, and pincode.";
            };
            case "OFFER_PREPAID" -> switch (lang) {
                case HI -> "जी हां, आप इस ऑर्डर को ऑनलाइन (prepaid) पेमेंट में बदल सकते हैं। क्या मैं आपके लिए प्रीपेड स्विच कन्फर्म कर दूं?";
                case TA -> "ஆம், நீங்கள் ஆன்லைன் கட்டணத்திற்கு (Prepaid) மாற்றலாம். நான் தொடரலாமா?";
                default -> "Yes, you can switch this COD shipment to online (prepaid) payment. Would you like me to proceed and send the payment link?";
            };
            case "PREPAID_CONFIRMED" -> switch (lang) {
                case HI -> "आपका शिपमेंट (" + awb + ") Prepaid Pending में बदल दिया गया है। भुगतान की पुष्टि होते ही हम आपकी डिलीवरी शेड्यूल कर देंगे।";
                case TA -> "உங்கள் பார்சல் (" + awb + ") Prepaid Pending ஆக மாற்றப்பட்டுள்ளது. கட்டணம் உறுதிசெய்யப்பட்டதும் டெலிவரி நேரத்தை திட்டமிடலாம்.";
                default -> "Your shipment (" + awb + ") has been switched to Prepaid Pending. Once your online payment is confirmed, let us know and we'll schedule your delivery.";
            };
            case "CONFIRM_REFUSAL" -> switch (lang) {
                case HI -> "क्या आप वाकई इस ऑर्डर (" + awb + ") को लेने से मना करना चाहते हैं और इसे वापस (RTO) भेज दें?";
                case TA -> "இந்த ஆர்டரை (" + awb + ") ரத்து செய்து திருப்பி (RTO) அனுப்ப உறுதிப்படுத்துகிறீர்களா?";
                default -> "Just to confirm — would you like to refuse this shipment (" + awb + ") and return it to the seller (RTO)?";
            };
            case "RTO_CONFIRMED" -> switch (lang) {
                case HI -> "आपकी पुष्टि दर्ज कर ली गई है। शिपमेंट " + awb + " वापस भेजने (RTO) की प्रक्रिया शुरू हो गई है।";
                case TA -> "உறுதிசெய்யப்பட்டது. உங்கள் பார்சல் " + awb + " திருப்பி அனுப்பும் (RTO) செயல்முறை தொடங்கப்பட்டுள்ளது.";
                default -> "Understood. We have confirmed the return to origin (RTO) for shipment " + awb + ".";
            };
            case "VERIFY_ORDER" -> switch (lang) {
                case HI -> "कभी-कभी परिवार का कोई अन्य सदस्य ऑर्डर कर देता है। क्या आप कृपया उनसे जांच कर सकते हैं? यदि यह आपका नहीं है तो बताएं, हम इसे RTO कर देंगे।";
                case TA -> "சில நேரங்களில் குடும்ப உறுப்பினர் ஆர்டர் செய்திருக்கலாம். தயவுசெய்து சரிபார்த்து சொல்லுங்கள்; இல்லையெனில் இதை திருப்பி அனுப்புகிறோம்.";
                default -> "Sometimes another family member may have placed an order. Could you please check with them? If it wasn't ordered, let us know and we'll process the return.";
            };
            case "ESCALATE_APOLOGY" -> switch (lang) {
                case HI -> "असुविधा के लिए हमें खेद है। मैं यह बातचीत तुरंत हमारी सपोर्ट टीम को सौंप रहा हूं जो आपकी मदद करेंगे।";
                case TA -> "சிரமத்திற்கு மன்னிக்கவும். இந்த உரையாடலை உடனடியாக எங்கள் ஆதரவு குழுவிடம் ஒப்படைக்கிறேன்.";
                default -> "I'm sorry for the trouble you've experienced. I'm handing this conversation directly to a human support agent right now.";
            };
            case "CLOSE_ABUSIVE" -> switch (lang) {
                case HI -> "मैं यह बातचीत यहाँ समाप्त कर रहा हूं और इसे हमारी सपोर्ट टीम को भेज रहा हूं।";
                case TA -> "இந்த உரையாடலை நான் முடித்து ஆதரவு குழுவிற்கு அனுப்புகிறேன்.";
                default -> "I'm ending automated chat here and passing this thread to our support desk for review.";
            };
            case "OPT_OUT_ACK" -> switch (lang) {
                case HI -> "आपका अनुरोध दर्ज कर लिया गया है। अब आपको कोई संदेश नहीं भेजा जाएगा।";
                case TA -> "உங்கள் விருப்பம் பதிவு செய்யப்பட்டது. இனி செய்திகள் அனுப்பப்பட மாட்டாது.";
                default -> "Understood — you've been opted out and will not receive any further messages from us.";
            };
            case "NO_PROMISE" -> switch (lang) {
                case HI -> "क्षमा करें, मैं छूट, रिफंड या मुफ्त डिलीवरी का वादा नहीं कर सकता। क्या आप " + slotText + " पर दोबारा डिलीवरी चाहते हैं या ऑर्डर वापस (RTO) कर दें?";
                case TA -> "மன்னிக்கவும், என்னால் தள்ளுபடி, பணம் திரும்புதல் அல்லது இலவச டெலிவரி வழங்க முடியாது. " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா அல்லது திருப்பி அனுப்பலாமா?";
                default -> "I'm unable to offer discounts, refunds, or free delivery. Would you like to schedule a reattempt for " + slotText + ", or return the shipment (RTO)?";
            };
            case "REDIRECT" -> switch (lang) {
                case HI -> "मैं केवल आपके शिपमेंट (" + awb + ") की डिलीवरी में मदद कर सकता हूं। क्या हम इसे " + slotText + " को दोबारा डिलीवर करें?";
                case TA -> "நான் உங்கள் பார்சல் (" + awb + ") டெலிவரிக்கு மட்டுமே உதவ முடியும். " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா?";
                default -> "I can only help with your delivery (" + awb + "). Would you like to reschedule for " + slotText + ", update your address, or switch to online payment?";
            };
            default -> switch (lang) {
                case HI -> "मैं आपकी कैसे मदद करूं? आप डिलीवरी रीशेड्यूल (" + slotText + "), पता अपडेट, या ऑनलाइन पेमेंट चुन सकते हैं।";
                case TA -> "நான் எப்படி உதவட்டும்? நீங்கள் மறு-டெலிவரி (" + slotText + "), முகவரி மாற்றம், அல்லது ஆன்லைன் கட்டணத்தைத் தேர்ந்தெடுக்கலாம்.";
                default -> "How can I help with shipment " + awb + "? You can reschedule for " + slotText + ", update your address securely, or switch to online payment.";
            };
        };
    }
}
