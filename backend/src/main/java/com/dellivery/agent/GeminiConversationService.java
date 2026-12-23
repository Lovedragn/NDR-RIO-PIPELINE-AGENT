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
import java.util.Map;

/**
 * System Two language generation layer.
 * Generates natural multilingual replies (English, Hindi, Hinglish, Tamil)
 * with strict safety guardrails: no discounts, no refunds, no free delivery promises,
 * and ONLY PII-scrubbed text ever leaves the backend.
 */
@Service
public class GeminiConversationService {

    private static final Logger log = LoggerFactory.getLogger(GeminiConversationService.class);

    private final AppProperties.Gemini props;
    private final RestClient restClient;

    public GeminiConversationService(AppProperties properties, RestClient.Builder builder) {
        this.props = properties.gemini();
        this.restClient = builder.build();
    }

    public String generateReply(Language language, String actionHint, String sanitizedCustomerMsg,
                                String awb, NdrReason reason, LocalDate offeredDate, String offeredSlot) {
        if (!props.isLiveConfigured()) {
            return templateReply(language, actionHint, awb, offeredDate, offeredSlot);
        }
        try {
            String prompt = buildPrompt(language, actionHint, sanitizedCustomerMsg, awb, reason, offeredDate, offeredSlot);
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
                return templateReply(language, actionHint, awb, offeredDate, offeredSlot);
            }
            return enforceNoFalsePromises(text.trim(), language, actionHint, awb, offeredDate, offeredSlot);
        } catch (RuntimeException ex) {
            log.warn("Gemini generative unavailable ({}), using template reply.", ex.getMessage());
            return templateReply(language, actionHint, awb, offeredDate, offeredSlot);
        }
    }

    private String buildPrompt(Language lang, String actionHint, String sanitizedMsg,
                               String awb, NdrReason reason, LocalDate offeredDate, String offeredSlot) {
        return """
                You are Dellivery's polite COD shipment rescue assistant.
                Reply concisely (1-2 sentences) in %s.
                Rules: NEVER promise discounts, refunds, or free delivery. NEVER ask for phone numbers in chat.
                Do not argue if customer says they did not order.
                AWB: %s | NDR Reason: %s | Required Action: %s | Offered Date: %s | Slot: %s
                Customer message (PII scrubbed): %s
                """.formatted(lang.getLabel(), awb, reason, actionHint,
                offeredDate != null ? offeredDate : "N/A",
                offeredSlot != null ? offeredSlot : "N/A",
                sanitizedMsg == null ? "" : sanitizedMsg);
    }

    private String enforceNoFalsePromises(String candidate, Language lang, String actionHint,
                                          String awb, LocalDate offeredDate, String offeredSlot) {
        String lower = candidate.toLowerCase();
        if (lower.contains("discount") || lower.contains("refund") || lower.contains("free delivery") || lower.contains("waive")) {
            return templateReply(lang, actionHint, awb, offeredDate, offeredSlot);
        }
        return candidate;
    }

    public String templateReply(Language lang, String actionHint, String awb, LocalDate date, String slot) {
        String slotText = (date != null ? date.toString() : "the next available day") +
                (slot != null ? " (" + slot + ")" : "");

        return switch (actionHint) {
            case "INITIAL_OFFER" -> switch (lang) {
                case HI -> "नमस्ते! आपके COD शिपमेंट (" + awb + ") की डिलीवरी पूरी नहीं हो पाई। क्या हम इसे " + slotText + " को दोबारा डिलीवर करें? आप पता बदल सकते हैं या ऑनलाइन भुगतान भी चुन सकते हैं।";
                case HINGLISH -> "Hi! Aapka COD shipment (" + awb + ") deliver nahi ho paya. Kya hum " + slotText + " ko reattempt karein? Aap address update ya online payment bhi choose kar sakte hain.";
                case TA -> "வணக்கம்! உங்கள் COD பார்சல் (" + awb + ") டெலிவரி செய்ய முடியவில்லை. " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா? முகவரியை மாற்றவோ ஆன்லைன் கட்டணம் செலுத்தவோ முடியும்.";
                default -> "Hi! We couldn't complete delivery for your COD shipment (" + awb + "). Shall we reattempt on " + slotText + "? You can also update your address or switch to online payment.";
            };
            case "REMINDER" -> switch (lang) {
                case HI -> "रिमाइंडर: आपका शिपमेंट (" + awb + ") हमारे पास सुरक्षित है। कृपया बताएं कि क्या हम " + slotText + " को डिलीवरी करें, अन्यथा हमारी टीम आपसे संपर्क करेगी।";
                case HINGLISH -> "Reminder: Aapka shipment (" + awb + ") abhi hold par hai. Please confirm karein kya " + slotText + " ko deliver karein, warna humari support team contact karegi.";
                case TA -> "நினைவூட்டல்: உங்கள் பார்சல் (" + awb + ") காத்திருப்பில் உள்ளது. " + slotText + " அன்று டெலிவரி செய்யலாமா என்பதைத் தெரிவிக்கவும்.";
                default -> "Friendly reminder: Your shipment (" + awb + ") is awaiting instructions. Please confirm if " + slotText + " works, otherwise our support team will follow up.";
            };
            case "ASK_RESCHEDULE_CONFIRM" -> switch (lang) {
                case HI -> "बिल्कुल! क्या मैं " + slotText + " के लिए आपकी डिलीवरी रीशेड्यूल कन्फर्म कर दूं?";
                case HINGLISH -> "Great! Kya main " + slotText + " ke liye aapki delivery reschedule confirm kar doon?";
                case TA -> "சரி! " + slotText + " அன்று உங்கள் டெலிவரியை உறுதிப்படுத்தலாமா?";
                default -> "Great! Would you like me to confirm your delivery reattempt for " + slotText + "?";
            };
            case "INVALID_DATE" -> switch (lang) {
                case HI -> "माफ़ कीजिए, रविवार को या 3 दिन के बाद डिलीवरी उपलब्ध नहीं है। कृपया " + slotText + " के लिए कन्फर्म करें।";
                case HINGLISH -> "Sorry, Sundays ya 3 days se zyada ahead slot available nahi hai. Kya hum " + slotText + " schedule karein?";
                case TA -> "மன்னிக்கவும், ஞாயிறு அல்லது 3 நாட்களுக்குப் பிறகு டெலிவரி இல்லை. " + slotText + " அன்று முயற்சிக்கலாமா?";
                default -> "Sorry, deliveries aren't available on Sundays or beyond 3 days ahead. Would " + slotText + " work instead?";
            };
            case "REATTEMPT_CONFIRMED" -> switch (lang) {
                case HI -> "धन्यवाद! आपकी डिलीवरी " + slotText + " के लिए कन्फर्म कर दी गई है (AWB: " + awb + ")।";
                case HINGLISH -> "Done! Aapki delivery " + slotText + " ke liye confirm ho gayi hai (AWB: " + awb + ").";
                case TA -> "நன்றி! உங்கள் டெலிவரி " + slotText + " அன்று உறுதிசெய்யப்பட்டது (AWB: " + awb + ").";
                default -> "Confirmed! Your delivery reattempt is scheduled for " + slotText + " (AWB: " + awb + ").";
            };
            case "REQUEST_ADDRESS_CARD" -> switch (lang) {
                case HI -> "अपनी प्राइवेसी के लिए कृपया चैट में पूरा पता न लिखें। नीचे दिए गए सुरक्षित एड्रेस फॉर्म में मकान नंबर, गली, लैंडमार्क, शहर और पिनकोड भरें।";
                case HINGLISH -> "Privacy ke liye please chat mein raw address mat bhejein. Neeche diye gaye secure address card mein house no., street, landmark, city aur pincode bharein.";
                case TA -> "உங்கள் பாதுகாப்புக்காக சாட்டில் முகவரியை எழுத வேண்டாம். கீழே உள்ள பாதுகாப்பான முகவரி படிவத்தில் வீட்டு எண், தெரு, அடையாளம், நகரம் மற்றும் பின்கோடை நிரப்பவும்.";
                default -> "For your privacy, please don't paste your address in chat. Use the secure Address Card below to enter house no., street, landmark, city, and pincode.";
            };
            case "OFFER_PREPAID" -> switch (lang) {
                case HI -> "जी हां, आप इस ऑर्डर को ऑनलाइन (prepaid) पेमेंट में बदल सकते हैं। क्या मैं आपके लिए प्रीपेड स्विच कन्फर्म कर दूं?";
                case HINGLISH -> "Haan ji, aap online payment (prepaid) mein switch kar sakte hain. Kya main proceed karke payment link trigger kar doon?";
                case TA -> "ஆம், நீங்கள் ஆன்லைன் கட்டணத்திற்கு (Prepaid) மாற்றலாம். நான் தொடரலாமா?";
                default -> "Yes, you can switch this COD shipment to online (prepaid) payment. Would you like me to proceed and send the payment link?";
            };
            case "PREPAID_CONFIRMED" -> switch (lang) {
                case HI -> "धन्यवाद! आपका पेमेंट मोड PREPAID में बदल दिया गया है। पेमेंट लिंक जल्द ही शेयर किया जाएगा।";
                case HINGLISH -> "Done! Payment mode PREPAID mein update ho gaya hai. Payment link trigger kar diya gaya hai.";
                case TA -> "நன்றி! உங்கள் கட்டண முறை PREPAID ஆக மாற்றப்பட்டது. கட்டண இணைப்பு அனுப்பப்படும்.";
                default -> "Confirmed! Your shipment has been switched to PREPAID and a payment link has been triggered.";
            };
            case "CONFIRM_REFUSAL" -> switch (lang) {
                case HI -> "क्या आप वाकई इस ऑर्डर (" + awb + ") को लेने से मना करना चाहते हैं और इसे वापस (RTO) भेज दें?";
                case HINGLISH -> "Confirm karne ke liye: kya aap is order (" + awb + ") ko cancel / return (RTO) karna chahte hain?";
                case TA -> "இந்த ஆர்டரை (" + awb + ") ரத்து செய்து திருப்பி (RTO) அனுப்ப உறுதிப்படுத்துகிறீர்களா?";
                default -> "Just to confirm — would you like to refuse this shipment (" + awb + ") and return it to the seller (RTO)?";
            };
            case "RTO_CONFIRMED" -> switch (lang) {
                case HI -> "आपकी पुष्टि दर्ज कर ली गई है। शिपमेंट " + awb + " वापस भेजने (RTO) की प्रक्रिया शुरू हो गई है।";
                case HINGLISH -> "Confirm ho gaya. Shipment " + awb + " ke liye return (RTO) process initiate kar diya gaya hai.";
                case TA -> "உறுதிசெய்யப்பட்டது. உங்கள் பார்சல் " + awb + " திருப்பி அனுப்பும் (RTO) செயல்முறை தொடங்கப்பட்டுள்ளது.";
                default -> "Understood. We have confirmed the return to origin (RTO) for shipment " + awb + ".";
            };
            case "VERIFY_ORDER" -> switch (lang) {
                case HI -> "कभी-कभी परिवार का कोई अन्य सदस्य ऑर्डर कर देता है। क्या आप कृपया उनसे जांच कर सकते हैं? यदि यह आपका नहीं है तो बताएं, हम इसे RTO कर देंगे।";
                case HINGLISH -> "Kabhi-kabhi family member order place kar dete hain. Kya aap please check kar sakte hain? Agar nahi hai toh batayein, hum return (RTO) mark kar denge.";
                case TA -> "சில நேரங்களில் குடும்ப உறுப்பினர் ஆர்டர் செய்திருக்கலாம். தயவுசெய்து சரிபார்த்து சொல்லுங்கள்; இல்லையெனில் இதை திருப்பி அனுப்புகிறோம்.";
                default -> "Sometimes another family member may have placed an order. Could you please check with them? If it wasn't ordered, let us know and we'll process the return.";
            };
            case "ESCALATE_APOLOGY" -> switch (lang) {
                case HI -> "असुविधा के लिए हमें खेद है। मैं यह बातचीत तुरंत हमारी सपोर्ट टीम को सौंप रहा हूं जो आपकी मदद करेंगे।";
                case HINGLISH -> "Is inconvenience ke liye sorry! Main ye conversation turant humari human support team ko handover kar raha hoon.";
                case TA -> "சிரமத்திற்கு மன்னிக்கவும். இந்த உரையாடலை உடனடியாக எங்கள் ஆதரவு குழுவிடம் ஒப்படைக்கிறேன்.";
                default -> "I'm sorry for the trouble you've experienced. I'm handing this conversation directly to a human support agent right now.";
            };
            case "CLOSE_ABUSIVE" -> switch (lang) {
                case HI -> "मैं यह बातचीत यहाँ समाप्त कर रहा हूं और इसे हमारी सपोर्ट टीम को भेज रहा हूं।";
                case HINGLISH -> "Main is conversation ko abhi close kar raha hoon aur support desk ko escalate kar raha hoon.";
                case TA -> "இந்த உரையாடலை நான் முடித்து ஆதரவு குழுவிற்கு அனுப்புகிறேன்.";
                default -> "I'm ending automated chat here and passing this thread to our support desk for review.";
            };
            case "OPT_OUT_ACK" -> switch (lang) {
                case HI -> "आपका अनुरोध दर्ज कर लिया गया है। अब आपको कोई संदेश नहीं भेजा जाएगा।";
                case HINGLISH -> "Aapka opt-out note kar liya gaya hai. Ab aapko koi aur messages nahi bheje jayenge.";
                case TA -> "உங்கள் விருப்பம் பதிவு செய்யப்பட்டது. இனி செய்திகள் அனுப்பப்பட மாட்டாது.";
                default -> "Understood — you've been opted out and will not receive any further messages from us.";
            };
            case "NO_PROMISE" -> switch (lang) {
                case HI -> "क्षमा करें, मैं छूट, रिफंड या मुफ्त डिलीवरी का वादा नहीं कर सकता। क्या आप " + slotText + " पर दोबारा डिलीवरी चाहते हैं या ऑर्डर वापस (RTO) कर दें?";
                case HINGLISH -> "Sorry, main discount, refund ya free delivery promise nahi kar sakta. Kya aap " + slotText + " par reattempt chahte hain ya order return (RTO) karein?";
                case TA -> "மன்னிக்கவும், என்னால் தள்ளுபடி, பணம் திரும்புதல் அல்லது இலவச டெலிவரி வழங்க முடியாது. " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா அல்லது திருப்பி அனுப்பலாமா?";
                default -> "I'm unable to offer discounts, refunds, or free delivery. Would you like to schedule a reattempt for " + slotText + ", or return the shipment (RTO)?";
            };
            case "REDIRECT" -> switch (lang) {
                case HI -> "मैं केवल आपके शिपमेंट (" + awb + ") की डिलीवरी में मदद कर सकता हूं। क्या हम इसे " + slotText + " को दोबारा डिलीवर करें?";
                case HINGLISH -> "Main sirf aapke shipment (" + awb + ") ki delivery mein help kar sakta hoon. Kya hum " + slotText + " ko reattempt karein?";
                case TA -> "நான் உங்கள் பார்சல் (" + awb + ") டெலிவரிக்கு மட்டுமே உதவ முடியும். " + slotText + " அன்று மீண்டும் முயற்சிக்கலாமா?";
                default -> "I can only help with your delivery (" + awb + "). Would you like to reschedule for " + slotText + ", update your address, or switch to online payment?";
            };
            default -> switch (lang) {
                case HI -> "मैं आपकी कैसे मदद करूं? आप डिलीवरी रीशेड्यूल (" + slotText + "), पता अपडेट, या ऑनलाइन पेमेंट चुन सकते हैं।";
                case HINGLISH -> "Main kaise help kar sakta hoon? Aap reschedule (" + slotText + "), address update, ya online payment choose kar sakte hain.";
                case TA -> "நான் எப்படி உதவட்டும்? நீங்கள் மறு-டெலிவரி (" + slotText + "), முகவரி மாற்றம், அல்லது ஆன்லைன் கட்டணத்தைத் தேர்ந்தெடுக்கலாம்.";
                default -> "How can I help with shipment " + awb + "? You can reschedule for " + slotText + ", update your address securely, or switch to online payment.";
            };
        };
    }
}
