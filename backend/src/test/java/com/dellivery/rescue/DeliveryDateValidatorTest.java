package com.dellivery.rescue;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryDateValidatorTest {

    private final DeliveryDateValidator validator = new DeliveryDateValidator();

    @Test
    void rejectsSundayAndDatesBeyondThreeDays() {
        LocalDate sunday = LocalDate.now();
        while (sunday.getDayOfWeek() != DayOfWeek.SUNDAY) {
            sunday = sunday.plusDays(1);
        }
        assertFalse(validator.validate(sunday, "evening").valid());
        assertFalse(validator.validate(LocalDate.now().plusDays(5), "morning").valid());
        assertFalse(validator.validate(LocalDate.now().minusDays(1), "afternoon").valid());
    }

    @Test
    void acceptsValidNextNonSundaySlot() {
        LocalDate validDate = validator.nextValidDate(LocalDate.now().plusDays(1));
        assertNotEquals(DayOfWeek.SUNDAY, validDate.getDayOfWeek());
        if (!validDate.isAfter(LocalDate.now().plusDays(3))) {
            assertTrue(validator.validate(validDate, "evening").valid());
        }
    }
}
