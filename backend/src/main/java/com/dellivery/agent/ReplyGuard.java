package com.dellivery.agent;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.regex.Pattern;

/** Checks model output before a customer sees it. A safety net, not a proof. */
final class ReplyGuard {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    private static final Pattern MONEY = Pattern.compile(
            "discount|refund|cash ?back|waive|free (re)?delivery|छूट|रिफंड|रिफ़ंड|मुफ्त|मुफ़्त|தள்ளுபடி|இலவச|ரீஃபண்ட்|பணம் திரும்ப", FLAGS);

    private static final Pattern DONE = Pattern.compile(
            "you'?re all set|(is|has been|have been|i'?ve|i have) (now )?(confirmed|scheduled|rescheduled|cancelled|canceled|switched|updated)"
            + "|कन्फर्म कर (दी|दिया)|शेड्यूल कर दी|बदल दिया|உறுதிசெய்யப்பட்டது|மாற்றப்பட்டுள்ளது", FLAGS);

    private static final Pattern LINK_OR_PHONE = Pattern.compile("https?://|www\\.|(?<!\\d)[6-9]\\d{9}(?!\\d)", FLAGS);

    private ReplyGuard() {
    }

    /** Returns "" when the response is missing or was cut off. */
    static String extractText(JsonNode root) {
        if (root == null) return "";
        JsonNode candidate = root.path("candidates").path(0);
        if (!"STOP".equals(candidate.path("finishReason").asText("STOP"))) return "";
        StringBuilder text = new StringBuilder();
        for (JsonNode part : candidate.path("content").path("parts")) {
            if (!part.path("thought").asBoolean(false)) text.append(part.path("text").asText(""));
        }
        return text.toString().trim();
    }

    static boolean isSafe(String reply, String awb, String state) {
        String text = awb == null || awb.isBlank() ? reply : reply.replace(awb, "");
        if (text.length() > 600) return false;
        if (MONEY.matcher(text).find() || LINK_OR_PHONE.matcher(text).find()) return false;
        return "RESOLVED".equals(state) || !DONE.matcher(text).find();
    }
}
