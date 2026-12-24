package com.dellivery.safety;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic opt-out / STOP detector across English, Hindi, Hinglish, and Tamil.
 * Runs synchronously BEFORE any AI model call.
 */
@Service
public class StopDetectionService {

    private static final Pattern EXACT_STOP = Pattern.compile(
            "(?i)^\\s*(stop|unsubscribe|opt[\\s-]?out|dnd|band\\s*karo|ruko|mat\\s*bhejo|msg\\s*mat\\s*karo)\\s*[.!?]*\\s*$"
    );

    private static final List<String> OPT_OUT_PHRASES = List.of(
            "stop messaging",
            "stop texting",
            "stop sending",
            "do not message",
            "don't message",
            "dont message",
            "do not contact",
            "don't contact",
            "dont contact",
            "remove my number",
            "opt out",
            "opt-out",
            "unsubscribe",
            "stop whatsapp",
            "message mat karo",
            "msg mat karo",
            "message band karo",
            "band karo",
            "mat bhejo",
            "संदेश बंद",
            "मैसेज मत करो",
            "मैसेज बंद",
            "செய்தி அனுப்ப வேண்டாம்",
            "மெசேஜ் அனுப்பாதீங்க",
            "நிறுத்து"
    );

    public boolean isOptOut(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return false;
        }
        String trimmed = rawText.trim();
        if (EXACT_STOP.matcher(trimmed).matches()) {
            return true;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (String phrase : OPT_OUT_PHRASES) {
            if (lower.contains(phrase)) {
                return true;
            }
        }
        return false;
    }
}
