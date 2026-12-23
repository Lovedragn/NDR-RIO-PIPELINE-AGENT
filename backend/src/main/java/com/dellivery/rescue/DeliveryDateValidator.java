package com.dellivery.rescue;

import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces TMS delivery scheduling constraints:
 * - Date must be today through today + 3 days (IST)
 * - Sundays are not allowed
 * - Slots: morning, afternoon, evening (strict, no silent fallback)
 * - Same-day slot cutoffs in IST (morning < 09:00, afternoon < 13:00, evening < 17:00)
 */
@Service
public class DeliveryDateValidator {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final Set<String> VALID_SLOTS = Set.of("morning", "afternoon", "evening");
    private static final List<String> ORDERED_SLOTS = List.of("morning", "afternoon", "evening");
    private static final LocalTime MORNING_CUTOFF = LocalTime.of(9, 0);
    private static final LocalTime AFTERNOON_CUTOFF = LocalTime.of(13, 0);
    private static final LocalTime EVENING_CUTOFF = LocalTime.of(17, 0);

    private final Clock clock;

    public DeliveryDateValidator() {
        this(Clock.system(IST));
    }

    public DeliveryDateValidator(Clock clock) {
        this.clock = clock.withZone(IST);
    }

    public ValidationResult validate(LocalDate date, String slot) {
        LocalDate today = LocalDate.now(clock);
        LocalTime nowIst = LocalTime.now(clock);
        String fallbackSlot = nextAvailableSlot(today, nowIst);
        LocalDate fallbackDate = fallbackSlot != null ? today : nextValidDateWithinWindow(today.plusDays(1), today);
        String effectiveFallbackSlot = fallbackSlot != null ? fallbackSlot : "morning";

        if (date == null) {
            return new ValidationResult(false, ReasonCode.MISSING_DATE,
                    "Delivery date is required.", fallbackDate, effectiveFallbackSlot);
        }
        if (date.isBefore(today)) {
            return new ValidationResult(false, ReasonCode.PAST_DATE,
                    "Delivery date cannot be in the past.", fallbackDate, effectiveFallbackSlot);
        }
        if (date.isAfter(today.plusDays(3))) {
            LocalDate maxValid = latestValidDateWithinWindow(today);
            return new ValidationResult(false, ReasonCode.BEYOND_WINDOW,
                    "Delivery date must be within today through 3 days ahead.", maxValid, "evening");
        }
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            LocalDate next = nextValidDateWithinWindow(date.plusDays(1), today);
            return new ValidationResult(false, ReasonCode.SUNDAY,
                    "Deliveries are not allowed on Sundays.", next, next.equals(today) ? effectiveFallbackSlot : "evening");
        }
        String normalized = normalizeSlot(slot);
        if (normalized == null) {
            return new ValidationResult(false, ReasonCode.INVALID_SLOT,
                    "Slot must be morning, afternoon, or evening.", date,
                    date.equals(today) ? effectiveFallbackSlot : "evening");
        }
        if (date.equals(today) && isSlotPastCutoff(normalized, nowIst)) {
            String nextTodaySlot = nextAvailableSlotAfter(normalized, nowIst);
            if (nextTodaySlot != null) {
                return new ValidationResult(false, ReasonCode.PAST_CUTOFF,
                        "Today's " + normalized + " slot cutoff has passed.", today, nextTodaySlot);
            }
            LocalDate nextDay = nextValidDateWithinWindow(today.plusDays(1), today);
            return new ValidationResult(false, ReasonCode.PAST_CUTOFF,
                    "Today's delivery slots have closed.", nextDay, "morning");
        }
        return new ValidationResult(true, ReasonCode.VALID, "Valid delivery slot.", date, normalized);
    }

    public LocalDate nextValidDate(LocalDate fromDate) {
        LocalDate candidate = fromDate;
        while (candidate.getDayOfWeek() == DayOfWeek.SUNDAY) {
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    private LocalDate nextValidDateWithinWindow(LocalDate fromDate, LocalDate today) {
        LocalDate max = today.plusDays(3);
        LocalDate candidate = nextValidDate(fromDate);
        if (candidate.isAfter(max)) {
            return latestValidDateWithinWindow(today);
        }
        return candidate;
    }

    private LocalDate latestValidDateWithinWindow(LocalDate today) {
        LocalDate candidate = today.plusDays(3);
        while (candidate.getDayOfWeek() == DayOfWeek.SUNDAY && candidate.isAfter(today)) {
            candidate = candidate.minusDays(1);
        }
        return candidate;
    }

    private boolean isSlotPastCutoff(String slot, LocalTime nowIst) {
        return switch (slot) {
            case "morning" -> !nowIst.isBefore(MORNING_CUTOFF);
            case "afternoon" -> !nowIst.isBefore(AFTERNOON_CUTOFF);
            case "evening" -> !nowIst.isBefore(EVENING_CUTOFF);
            default -> true;
        };
    }

    private String nextAvailableSlot(LocalDate date, LocalTime nowIst) {
        for (String s : ORDERED_SLOTS) {
            if (!isSlotPastCutoff(s, nowIst)) {
                return s;
            }
        }
        return null;
    }

    private String nextAvailableSlotAfter(String currentSlot, LocalTime nowIst) {
        int idx = ORDERED_SLOTS.indexOf(currentSlot);
        for (int i = idx + 1; i < ORDERED_SLOTS.size(); i++) {
            String candidate = ORDERED_SLOTS.get(i);
            if (!isSlotPastCutoff(candidate, nowIst)) {
                return candidate;
            }
        }
        return null;
    }

    public LocalDate parseRequestedDate(String rawLower) {
        LocalDate today = LocalDate.now(clock);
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
        if (rawLower == null) return null;
        if (rawLower.contains("morning") || rawLower.contains("subah") || rawLower.contains("सुबह") || rawLower.contains("காலை")) {
            return "morning";
        }
        if (rawLower.contains("afternoon") || rawLower.contains("dopahar") || rawLower.contains("दोपहर") || rawLower.contains("மதியம்")) {
            return "afternoon";
        }
        if (rawLower.contains("evening") || rawLower.contains("shaam") || rawLower.contains("शाम") || rawLower.contains("மாலை")) {
            return "evening";
        }
        return null;
    }

    public String normalizeSlot(String slot) {
        if (slot == null || slot.isBlank()) return null;
        String lower = slot.trim().toLowerCase(Locale.ROOT);
        return VALID_SLOTS.contains(lower) ? lower : null;
    }

    public enum ReasonCode {
        VALID,
        MISSING_DATE,
        PAST_DATE,
        BEYOND_WINDOW,
        SUNDAY,
        INVALID_SLOT,
        PAST_CUTOFF
    }

    public record ValidationResult(boolean valid, ReasonCode reasonCode, String reason,
                                   LocalDate suggestedDate, String suggestedSlot) {}
}
