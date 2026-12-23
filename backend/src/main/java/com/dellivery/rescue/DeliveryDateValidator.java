package com.dellivery.rescue;

import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces TMS delivery scheduling constraints:
 * - Date must be today through today + 3 days (IST)
 * - Sundays are not allowed
 * - Slots: morning, afternoon, evening
 */
@Service
public class DeliveryDateValidator {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final Set<String> VALID_SLOTS = Set.of("morning", "afternoon", "evening");

    public ValidationResult validate(LocalDate date, String slot) {
        LocalDate today = LocalDate.now(IST);
        if (date == null) {
            return new ValidationResult(false, "Delivery date is required.", nextValidDate(today), normalizeSlot(slot));
        }
        if (date.isBefore(today)) {
            return new ValidationResult(false, "Delivery date cannot be in the past.", nextValidDate(today), normalizeSlot(slot));
        }
        if (date.isAfter(today.plusDays(3))) {
            return new ValidationResult(false, "Delivery date must be within today through 3 days ahead.", nextValidDate(today.plusDays(1)), normalizeSlot(slot));
        }
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            LocalDate fallback = date.plusDays(1);
            if (fallback.isAfter(today.plusDays(3))) {
                fallback = nextValidDate(today);
            }
            return new ValidationResult(false, "Deliveries are not allowed on Sundays.", fallback, normalizeSlot(slot));
        }
        String normalized = normalizeSlot(slot);
        if (!VALID_SLOTS.contains(normalized)) {
            return new ValidationResult(false, "Slot must be morning, afternoon, or evening.", date, "evening");
        }
        return new ValidationResult(true, "Valid delivery slot.", date, normalized);
    }

    public LocalDate nextValidDate(LocalDate fromDate) {
        LocalDate candidate = fromDate;
        while (candidate.getDayOfWeek() == DayOfWeek.SUNDAY) {
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    public LocalDate parseRequestedDate(String rawLower) {
        LocalDate today = LocalDate.now(IST);
        if (rawLower.contains("day after") || rawLower.contains("parso") || rawLower.contains("परसों") || rawLower.contains("நாளை மறுநாள்")) {
            return today.plusDays(2);
        }
        if (rawLower.contains("today") || rawLower.contains("aaj") || rawLower.contains("आज") || rawLower.contains("இன்று")) {
            return today;
        }
        if (rawLower.contains("sunday") || rawLower.contains("ravivar")) {
            for (int i = 0; i <= 7; i++) {
                if (today.plusDays(i).getDayOfWeek() == DayOfWeek.SUNDAY) return today.plusDays(i);
            }
        }
        if (rawLower.contains("tomorrow") || rawLower.contains("kal") || rawLower.contains("कल") || rawLower.contains("நாளை")) {
            return today.plusDays(1);
        }
        return nextValidDate(today.plusDays(1));
    }

    public String parseRequestedSlot(String rawLower) {
        if (rawLower.contains("morning") || rawLower.contains("subah") || rawLower.contains("सुबह") || rawLower.contains("காலை")) {
            return "morning";
        }
        if (rawLower.contains("afternoon") || rawLower.contains("dopahar") || rawLower.contains("दोपहर") || rawLower.contains("மதியம்")) {
            return "afternoon";
        }
        if (rawLower.contains("evening") || rawLower.contains("shaam") || rawLower.contains("शाम") || rawLower.contains("மாலை")) {
            return "evening";
        }
        return "evening";
    }

    public String normalizeSlot(String slot) {
        if (slot == null || slot.isBlank()) return "evening";
        String lower = slot.trim().toLowerCase(Locale.ROOT);
        return VALID_SLOTS.contains(lower) ? lower : "evening";
    }

    public record ValidationResult(boolean valid, String reason, LocalDate suggestedDate, String suggestedSlot) {}
}
