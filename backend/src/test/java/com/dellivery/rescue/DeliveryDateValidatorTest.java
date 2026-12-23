package com.dellivery.rescue;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryDateValidatorTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    // Wednesday 2026-12-23 08:00 IST (02:30 UTC) — all same-day slots open
    private static final Clock WED_MORNING_IST = Clock.fixed(Instant.parse("2026-12-23T02:30:00Z"), IST);
    private final DeliveryDateValidator validator = new DeliveryDateValidator(WED_MORNING_IST);

    @Test
    void rejectsSundayAndDatesBeyondThreeDays() {
        LocalDate sunday = LocalDate.of(2026, 12, 27);
        assertEquals(DayOfWeek.SUNDAY, sunday.getDayOfWeek());
        assertFalse(validator.validate(sunday, "evening").valid());
        assertFalse(validator.validate(LocalDate.of(2026, 12, 28), "morning").valid());
        assertFalse(validator.validate(LocalDate.of(2026, 12, 22), "afternoon").valid());
    }

    @Test
    void acceptsValidNextNonSundaySlot() {
        LocalDate validDate = validator.nextValidDate(LocalDate.of(2026, 12, 24));
        assertNotEquals(DayOfWeek.SUNDAY, validDate.getDayOfWeek());
        assertTrue(validator.validate(validDate, "evening").valid());
    }

    @Test
    void rejectsUnknownOrBlankSlotWithoutSilentEveningFallback() {
        LocalDate tomorrow = LocalDate.of(2026, 12, 24);
        DeliveryDateValidator.ValidationResult midnight = validator.validate(tomorrow, "midnight");
        assertFalse(midnight.valid());
        assertEquals(DeliveryDateValidator.ReasonCode.INVALID_SLOT, midnight.reasonCode());

        DeliveryDateValidator.ValidationResult blank = validator.validate(tomorrow, "   ");
        assertFalse(blank.valid());
        assertEquals(DeliveryDateValidator.ReasonCode.INVALID_SLOT, blank.reasonCode());

        DeliveryDateValidator.ValidationResult nullSlot = validator.validate(tomorrow, null);
        assertFalse(nullSlot.valid());
        assertEquals(DeliveryDateValidator.ReasonCode.INVALID_SLOT, nullSlot.reasonCode());
    }

    @Test
    void parseRequestedSlotReturnsNullWhenNoKeywordMatches() {
        assertNull(validator.parseRequestedSlot("deliver anytime"));
        assertEquals("morning", validator.parseRequestedSlot("tomorrow morning please"));
        assertEquals("afternoon", validator.parseRequestedSlot("dopahar ko"));
        assertEquals("evening", validator.parseRequestedSlot("शाम को"));
    }

    @Test
    void rejectsSameDaySlotPastIstCutoffAndSuggestsNextAvailable() {
        // Wednesday 2026-12-23 10:00 IST (04:30 UTC): morning (<09:00) closed, afternoon (<13:00) open
        Clock tenAmIst = Clock.fixed(Instant.parse("2026-12-23T04:30:00Z"), IST);
        DeliveryDateValidator lateMorningValidator = new DeliveryDateValidator(tenAmIst);

        DeliveryDateValidator.ValidationResult morningRes = lateMorningValidator.validate(LocalDate.of(2026, 12, 23), "morning");
        assertFalse(morningRes.valid());
        assertEquals(DeliveryDateValidator.ReasonCode.PAST_CUTOFF, morningRes.reasonCode());
        assertEquals(LocalDate.of(2026, 12, 23), morningRes.suggestedDate());
        assertEquals("afternoon", morningRes.suggestedSlot());

        // Wednesday 2026-12-23 18:00 IST (12:30 UTC): all today slots closed -> roll to tomorrow morning
        Clock sixPmIst = Clock.fixed(Instant.parse("2026-12-23T12:30:00Z"), IST);
        DeliveryDateValidator eveningClosedValidator = new DeliveryDateValidator(sixPmIst);

        DeliveryDateValidator.ValidationResult eveningRes = eveningClosedValidator.validate(LocalDate.of(2026, 12, 23), "evening");
        assertFalse(eveningRes.valid());
        assertEquals(DeliveryDateValidator.ReasonCode.PAST_CUTOFF, eveningRes.reasonCode());
        assertEquals(LocalDate.of(2026, 12, 24), eveningRes.suggestedDate());
        assertEquals("morning", eveningRes.suggestedSlot());
    }
}
