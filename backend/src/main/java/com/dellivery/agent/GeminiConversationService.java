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
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * System Two language generation layer (`gemini-3.5-flash-lite` by default).
 * Generates empathetic, context-aware multilingual replies (English, Hindi, Tamil)
 * with strict safety guardrails: no discounts, no refunds, no free delivery promises,
 * never claiming unexecuted TMS writes succeeded, and ONLY PII-scrubbed text ever leaves the backend.
 */
@Service
public class GeminiConversationService {

    private static final Logger log = LoggerFactory.getLogger(GeminiConversationService.class);

    private static final Set<String> TEMPLATE_ONLY = Set.of(
            "REATTEMPT_CONFIRMED", "RTO_CONFIRMED", "PREPAID_CONFIRMED", "TMS_WRITE_FAILED",
            "REQUEST_ADDRESS_CARD", "OPT_OUT_ACK", "CLOSE_ABUSIVE");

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
        if (actionHint != null && TEMPLATE_ONLY.contains(actionHint)) {
            return templateReply(language, actionHint, awb, offeredDate, offeredSlot);
        }
        if (!props.isLiveConfigured()) {
            return contextualFallbackReply(language, actionHint, sanitizedCustomerMsg, awb, offeredDate, offeredSlot, decision);
        }
        try {
            Map<String, Object> body = GeminiPrompts.replyRequest(language, actionHint, sanitizedCustomerMsg, awb, reason,
                    LocalDate.now(ZoneId.of("Asia/Kolkata")), offeredDate, offeredSlot,
                    recentHistory, contextSummary, customerProfileNote, conversationState, shipmentContext, decision);
            String text = ReplyGuard.extractText(callGemini(body));
            if (text.isBlank() || !ReplyGuard.isSafe(text, awb, conversationState)) {
                metrics.recordAiFailure();
                return contextualFallbackReply(language, actionHint, sanitizedCustomerMsg, awb, offeredDate, offeredSlot, decision);
            }
            return text;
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
            String text = ReplyGuard.extractText(callGemini(
                    GeminiPrompts.summaryRequest(previousSummary, olderTurns, status, intent, sentiment)));
            return text.isBlank() || text.length() > 700 ? null : text;
        } catch (RuntimeException ex) {
            metrics.recordAiFailure();
            return null;
        }
    }

    private JsonNode callGemini(Map<String, Object> body) {
        return restClient.post()
                .uri(props.generativeUrl() + "/" + props.generativeModel() + ":generateContent")
                .header("x-goog-api-key", props.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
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
                        ? "I completely understand how important this is for the birthday, and I'm really sorry for the frustrating delivery experience. "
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
        return templateReply(lang, actionHint, awb, date, slot);
    }

    public String reasonStarterReply(Language lang, NdrReason reason, String awb, LocalDate date, String slot) {
        Language safeLang = lang != null ? lang : Language.EN;
        NdrReason safeReason = reason != null ? reason : NdrReason.CUSTOMER_NOT_REACHABLE;
        String slotText = (date != null ? date.toString() : "the next available day") +
                (slot != null ? " (" + slot + ")" : "");

        return switch (safeReason) {
            case COD_NOT_READY -> switch (safeLang) {
                case HI -> "नमस्ते! आपके COD शिपमेंट (" + awb + ") की डिलीवरी कैश उपलब्ध न होने के कारण पूरी नहीं हो पाई। क्या आप ऑनलाइन (prepaid) पेमेंट में बदलना चाहते हैं, या " + slotText + " को दोबारा COD डिलीवरी कन्फर्म करें?";
                case TA -> "வணக்கம்! பணம் தயாராக இல்லாததால் உங்கள் COD பார்சல் (" + awb + ") டெலிவரி செய்ய முடியவில்லை. ஆன்லைன் கட்டணத்திற்கு (prepaid) மாற்றலாமா, அல்லது " + slotText + " அன்று மீண்டும் COD டெலிவரி செய்யலாமா?";
                default -> "Hi! Delivery for your COD shipment (" + awb + ") couldn't be completed because cash wasn't ready. Would you like to switch to online (prepaid) payment, or reattempt COD delivery on " + slotText + "?";
            };
            case FUTURE_DELIVERY_REQUESTED -> switch (safeLang) {
                case HI -> "नमस्ते! आपके अनुरोध के अनुसार शिपमेंट (" + awb + ") की डिलीवरी रोक दी गई थी। क्या हम इसे " + slotText + " को दोबारा डिलीवर करें? आप आज से 3 दिन के अंदर सुबह, दोपहर या शाम का कोई भी स्लॉट चुन सकते हैं।";
                case TA -> "வணக்கம்! உங்கள் கோரிக்கைப்படி பார்சல் (" + awb + ") டெலிவரி ஒத்திவைக்கப்பட்டது. " + slotText + " அன்று மீண்டும் டெலிவரி செய்யலாமா? அடுத்த 3 நாட்களில் காலை, மதியம் அல்லது மாலை நேரத்தைத் தேர்ந்தெடுக்கலாம்.";
                default -> "Hi! As requested, we held your shipment (" + awb + ") for a later delivery. Shall we reattempt on " + slotText + "? You can also pick another morning, afternoon, or evening slot within the next 3 days.";
            };
            case CUSTOMER_REFUSED -> switch (safeLang) {
                case HI -> "नमस्ते! आपके शिपमेंट (" + awb + ") की डिलीवरी मना किए जाने के रूप में दर्ज हुई है। कृपया बताएं: क्या आप ऑर्डर वापस (RTO) भेजना चाहते हैं, दोबारा डिलीवरी शेड्यूल करें, या आपने यह ऑर्डर नहीं किया था?";
                case TA -> "வணக்கம்! உங்கள் பார்சல் (" + awb + ") டெலிவரி நிராகரிக்கப்பட்டதாகப் பதிவாகியுள்ளது. தயவுசெய்து தெரிவிக்கவும்: இதை திருப்பி (RTO) அனுப்பலாமா, மீண்டும் டெலிவரி செய்யலாமா, அல்லது இது நீங்கள் ஆர்டர் செய்யவில்லையா?";
                default -> "Hi! Your shipment (" + awb + ") was marked as refused at delivery. Could you confirm if you'd like to return it to the seller (RTO), reschedule delivery, or if you didn't place this order?";
            };
            case ADDRESS_ISSUE -> templateReply(safeLang, "REQUEST_ADDRESS_CARD", awb, date, slot);
            case CUSTOMER_NOT_REACHABLE -> switch (safeLang) {
                case HI -> "नमस्ते! आपके शिपमेंट (" + awb + ") की डिलीवरी के समय आपसे संपर्क नहीं हो पाया। क्या हम इसे " + slotText + " को दोबारा डिलीवर करें, या आप पता अपडेट करना चाहते हैं?";
                case TA -> "வணக்கம்! உங்கள் பார்சல் (" + awb + ") டெலிவரியின்போது உங்களைத் தொடர்புகொள்ள முடியவில்லை. " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா, அல்லது முகவரியைப் புதுப்பிக்க வேண்டுமா?";
                default -> "Hi! We couldn't reach you at the door or by phone for shipment (" + awb + "). Shall we reattempt on " + slotText + ", or would you like to update your address?";
            };
        };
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
            case "REMINDER" -> switch (lang) {
                case HI -> "रिमाइंडर: आपका शिपमेंट (" + awb + ") हमारे पास सुरक्षित है। कृपया बताएं कि क्या हम " + slotText + " को डिलीवरी करें, अन्यथा हमारी टीम आपसे संपर्क करेगी।";
                case TA -> "நினைவூட்டல்: உங்கள் பார்சல் (" + awb + ") காத்திருப்பில் உள்ளது. " + slotText + " அன்று டெலிவரி செய்யலாமா என்பதைத் தெரிவிக்கவும்.";
                default -> "Friendly reminder: Your shipment (" + awb + ") is awaiting instructions. Please confirm if " + slotText + " works, otherwise our support team will follow up.";
            };
            case "PICK_SLOT" -> switch (lang) {
                case HI -> (date != null ? date.toString() : "अगले उपलब्ध दिन") + " के लिए कौन सा समय स्लॉट सही रहेगा? नीचे से चुनें: सुबह (Morning), दोपहर (Afternoon), या शाम (Evening)।";
                case TA -> (date != null ? date.toString() : "அடுத்த நாள்") + " அன்று எந்த நேரம் வசதியாக இருக்கும்? கீழே தேர்ந்தெடுக்கவும்: காலை (Morning), மதியம் (Afternoon), அல்லது மாலை (Evening).";
                default -> "Which delivery slot would you like to request for " + (date != null ? date.toString() : "the next available day") + "? Pick Morning, Afternoon, or Evening below.";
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
            case "CLARIFY_AMBIGUOUS" -> switch (lang) {
                case HI -> "जी, धन्यवाद! कृपया बताएं आप क्या चुनना चाहते हैं: कल दोबारा डिलीवरी, पता अपडेट, या ऑनलाइन पेमेंट?";
                case TA -> "நன்றி! தயவுசெய்து தெரிவிக்கவும்: மறு-டெலிவரி, முகவரி மாற்றம், அல்லது ஆன்லைன் கட்டணம்?";
                default -> "Thanks! How would you like to proceed with " + awb + " — reschedule delivery, update your address securely, or switch to online payment?";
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
