package com.dellivery.safety;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Mandatory local PII redaction gate executed BEFORE any external AI call
 * (see ADR-0001). Raw phone numbers, pincodes, emails, and address lines
 * are replaced with neutral placeholders.
 */
@Service
public class PiiProtectionService {

    // Indian mobile numbers (+91 / 0 / 10-digit starting 6-9) and generic long digit runs
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?:\\+?91[\\s-]?)?[6-9]\\d{4}[\\s-]?\\d{5}|\\b0\\d{10}\\b"
    );

    // 6-digit Indian pincode
    private static final Pattern PINCODE_PATTERN = Pattern.compile("\\b[1-9]\\d{5}\\b");

    // Email addresses
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}"
    );

    // Address fragment patterns (flat, house, door, apt, plot, sector, street, road, near, opposite)
    // Stops before existing placeholder tokens (`[`) so [PHONE]/[PINCODE]/[EMAIL] tags remain visible.
    private static final Pattern ADDRESS_PATTERN = Pattern.compile(
            "(?i)\\b(?:flat|house|h\\.\\s?no|door|d\\.\\s?no|apt|apartment|plot|block|sector|street|road|rd|lane|nagar|colony|enclave|vihar|marg|tower|floor|building|bldg|near|opp\\.?|opposite|behind|beside)\\b[^.!?\\n\\[]{0,80}"
    );

    public PiiScrubResult scrub(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return new PiiScrubResult("", false, List.of());
        }

        String text = rawText;
        List<String> categories = new ArrayList<>();

        if (EMAIL_PATTERN.matcher(text).find()) {
            text = EMAIL_PATTERN.matcher(text).replaceAll("[EMAIL]");
            categories.add("EMAIL");
        }
        if (PHONE_PATTERN.matcher(text).find()) {
            text = PHONE_PATTERN.matcher(text).replaceAll("[PHONE]");
            categories.add("PHONE");
        }
        if (PINCODE_PATTERN.matcher(text).find()) {
            text = PINCODE_PATTERN.matcher(text).replaceAll("[PINCODE]");
            categories.add("PINCODE");
        }
        if (ADDRESS_PATTERN.matcher(text).find()) {
            text = ADDRESS_PATTERN.matcher(text).replaceAll("[ADDRESS]");
            categories.add("ADDRESS");
        }

        return new PiiScrubResult(text, !categories.isEmpty(), categories);
    }

    public String maskPhoneForLog(String rawPhone) {
        if (rawPhone == null || rawPhone.length() < 4) return "****";
        return "******" + rawPhone.substring(rawPhone.length() - 4);
    }
}
